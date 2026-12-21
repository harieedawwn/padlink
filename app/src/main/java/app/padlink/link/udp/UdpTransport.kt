package app.padlink.link.udp

import android.content.Context
import android.os.Build
import android.os.SystemClock
import app.padlink.R
import app.padlink.core.DiscoveredPc
import app.padlink.core.LinkStatus
import app.padlink.core.PadState
import app.padlink.core.PadTransport
import app.padlink.core.RttTracker
import app.padlink.core.UdpPacket
import app.padlink.core.UdpPacketCodec
import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * UDP transport for both Wi-Fi LAN and USB tethering (same protocol on ports 47800/47801).
 * Never binds to a specific Network. Delegates socket I/O and buffer reuse to [UdpSocketIo].
 */
class UdpTransport(
    private val appContext: Context,
    private val onConnectedHost: (host: String, port: Int, name: String) -> Unit = { _, _, _ -> },
) : PadTransport {
    private enum class Phase { IDLE, DISCOVERING, CONNECTING, CONNECTED }

    private val io = UdpSocketIo()
    private val locks = UdpLocks(appContext)
    private val rttTracker = RttTracker(20)
    private val pcMap = LinkedHashMap<Int, DiscoveredPc>()

    private val _status = MutableStateFlow<LinkStatus>(LinkStatus.Idle)
    override val status: StateFlow<LinkStatus> = _status.asStateFlow()

    private val _discoveredPcs = MutableStateFlow<List<DiscoveredPc>>(emptyList())
    val discoveredPcs: StateFlow<List<DiscoveredPc>> = _discoveredPcs.asStateFlow()

    private val _jitterMs = MutableStateFlow<Int?>(null)
    val jitterMs: StateFlow<Int?> = _jitterMs.asStateFlow()

    private val _noBeaconFallback = MutableStateFlow(false)
    val noBeaconFallback: StateFlow<Boolean> = _noBeaconFallback.asStateFlow()

    private val _mode = MutableStateFlow(UdpMode.WIFI)
    val mode: StateFlow<UdpMode> = _mode.asStateFlow()

    override var onRumble: (strong: Float, weak: Float) -> Unit = { _, _ -> }

    @Volatile private var running = false
    @Volatile private var byePending = false
    @Volatile private var phase = Phase.IDLE
    @Volatile private var targetAddr: InetAddress? = null
    @Volatile private var targetPort = UdpConstants.PC_PORT
    @Volatile private var targetName = ""
    @Volatile private var activeSession = 0
    @Volatile private var clientId = 1
    @Volatile private var pendingTargetHost: String? = null
    @Volatile private var pendingTargetPort = UdpConstants.PC_PORT
    @Volatile private var pendingTargetName: String? = null

    private var worker: Thread? = null
    private var lastHelloMs = 0L
    private var lastFeedbackMs = 0L
    private var lastStatusPublishMs = 0L
    private var lastRumbleStrong = 0
    private var lastRumbleWeak = 0
    private var discoveryStartedMs = 0L

    fun setClientId(id: Int) { clientId = if (id == 0) 1 else id }

    fun startDiscovery(mode: UdpMode) {
        _mode.value = mode; pendingTargetHost = null; pendingTargetName = null
        if (running) beginDiscovering() else start()
    }

    fun connectTo(host: String, port: Int, name: String, mode: UdpMode) {
        _mode.value = mode; pendingTargetHost = host; pendingTargetPort = port; pendingTargetName = name
        if (running) beginConnecting(host, port, name) else start()
    }

    override fun start() {
        if (running) return
        if (!io.open()) { _status.value = LinkStatus.Error(appContext.getString(R.string.udp_error_socket)); return }
        running = true
        val host = pendingTargetHost
        if (host != null) beginConnecting(host, pendingTargetPort, pendingTargetName.orEmpty()) else beginDiscovering()
        worker = Thread(::runLoop, "PadLink-Udp").apply { start() }
    }

    override fun stop() {
        val shouldBye = phase == Phase.CONNECTED && activeSession != 0 && targetAddr != null
        if (shouldBye) byePending = true
        running = false
        if (shouldBye) joinWorker()
        phase = Phase.IDLE; byePending = false; io.close(); joinWorker(); worker = null
        locks.releaseAll(); clearSessionState()
        _discoveredPcs.value = emptyList(); _noBeaconFallback.value = false; _status.value = LinkStatus.Idle
    }

    private fun joinWorker() {
        try { worker?.join(150L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
    }

    override fun send(s: PadState): Boolean {
        if (phase != Phase.CONNECTED) return true
        val addr = targetAddr ?: return true
        val session = activeSession
        if (session == 0) return true
        return io.sendState(session, addr, targetPort, s, SystemClock.elapsedRealtime())
    }

    private fun beginDiscovering() {
        clearSessionState()
        phase = Phase.DISCOVERING
        discoveryStartedMs = SystemClock.elapsedRealtime()
        _noBeaconFallback.value = false
        synchronized(pcMap) {
            pcMap.clear()
        }
        _discoveredPcs.value = emptyList()
        locks.releaseWifi()
        locks.acquireMulticast()
        _status.value = LinkStatus.Waiting
    }

    private fun beginConnecting(host: String, port: Int, name: String) {
        val resolved = resolveIpv4Literal(host)
        if (resolved == null) {
            _status.value = LinkStatus.Error(appContext.getString(R.string.udp_error_invalid_ip))
            return
        }
        clearSessionState()
        targetAddr = resolved
        targetPort = port
        targetName = name.ifBlank { host }
        lastHelloMs = 0L
        phase = Phase.CONNECTING
        locks.releaseWifi()
        locks.acquireMulticast()
        _status.value = LinkStatus.Connecting
    }

    private fun resolveIpv4Literal(host: String): InetAddress? {
        val parts = host.trim().split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0 until 4) {
            val n = parts[i].toIntOrNull() ?: return null
            if (n !in 0..255) return null
            bytes[i] = n.toByte()
        }
        return try { InetAddress.getByAddress(bytes) } catch (_: Throwable) { null }
    }

    private fun clearSessionState() {
        activeSession = 0
        io.resetState()
        rttTracker.reset()
        _jitterMs.value = null
        if (lastRumbleStrong != 0 || lastRumbleWeak != 0) {
            lastRumbleStrong = 0
            lastRumbleWeak = 0
            onRumble(0f, 0f)
        }
    }

    private fun runLoop() {
        val phoneName = Build.MODEL.orEmpty().ifBlank { appContext.getString(R.string.udp_phone_fallback) }
        var cachedClientId = clientId
        var helloBytes = UdpPacketCodec.encodeHello(cachedClientId, phoneName)
        while (running) {
            val now = SystemClock.elapsedRealtime()
            val addr = targetAddr
            if (phase == Phase.CONNECTED && addr != null && activeSession != 0) {
                io.processRetransmits(activeSession, addr, targetPort, now)
            }
            when (phase) {
                Phase.DISCOVERING -> {
                    val empty = pruneBeacons(now)
                    if (empty && now - discoveryStartedMs >= UdpConstants.NO_BEACON_FALLBACK_MS) {
                        _noBeaconFallback.value = true
                    }
                }
                Phase.CONNECTING -> if (addr != null && now - lastHelloMs >= UdpConstants.HELLO_INTERVAL_MS) {
                    val curId = clientId
                    if (curId != cachedClientId) {
                        cachedClientId = curId
                        helloBytes = UdpPacketCodec.encodeHello(curId, phoneName)
                    }
                    lastHelloMs = now
                    io.sendControl(helloBytes, addr, targetPort)
                }
                Phase.CONNECTED -> if (now - lastFeedbackMs >= UdpConstants.FEEDBACK_TIMEOUT_MS) {
                    if (addr != null) beginConnecting(addr.hostAddress.orEmpty(), targetPort, targetName)
                    else beginDiscovering()
                }
                Phase.IDLE -> {}
            }
            try {
                val msg = io.receive(isConnected = phase == Phase.CONNECTED) ?: continue
                handleIncoming(msg, SystemClock.elapsedRealtime())
            } catch (_: SocketTimeoutException) {
            } catch (_: IOException) {
                if (!running) break
            }
        }
        val addr = targetAddr
        val session = activeSession
        if (byePending && addr != null && session != 0) {
            io.sendControl(UdpPacketCodec.encodeBye(session), addr, targetPort)
        }
    }

    private fun handleIncoming(msg: ReceivedDatagram, now: Long) {
        when (val pkt = msg.packet) {
            is UdpPacket.Beacon -> if (phase == Phase.DISCOVERING) {
                val host = msg.address.hostAddress ?: return
                val snapshot = synchronized(pcMap) {
                    pcMap[pkt.pcId] = DiscoveredPc(pkt.pcId, pkt.name, host, msg.port, now)
                    pcMap.values.toList()
                }
                _noBeaconFallback.value = false
                _discoveredPcs.value = snapshot
            }
            is UdpPacket.Welcome -> if (phase == Phase.CONNECTING && msg.address == targetAddr && msg.port == targetPort) {
                handleWelcome(pkt, now)
            }
            is UdpPacket.Feedback -> if (phase == Phase.CONNECTED && pkt.session == activeSession && msg.address == targetAddr && msg.port == targetPort) {
                handleFeedback(pkt, now)
            }
            is UdpPacket.Bye -> if (phase == Phase.CONNECTED && pkt.session == activeSession && msg.address == targetAddr && msg.port == targetPort) {
                beginDiscovering()
            }
            is UdpPacket.Hello, is UdpPacket.State -> {}
        }
    }

    private fun handleWelcome(pkt: UdpPacket.Welcome, now: Long) {
        if (pkt.status == UdpConstants.WELCOME_OK && pkt.slot in 1..4) {
            activeSession = pkt.session
            lastFeedbackMs = now
            lastStatusPublishMs = 0L
            phase = Phase.CONNECTED
            locks.releaseMulticast()
            locks.acquireLowLatencyIfWifi(isWifiMode = _mode.value == UdpMode.WIFI)
            _status.value = LinkStatus.Connected(name = targetName, rttMs = null)
            onConnectedHost(targetAddr?.hostAddress.orEmpty(), targetPort, targetName)
        } else {
            val res = when (pkt.status) {
                UdpConstants.WELCOME_FULL -> R.string.udp_error_full
                UdpConstants.WELCOME_DRIVER_MISSING -> R.string.udp_error_driver_missing
                else -> R.string.udp_error_driver_error
            }
            locks.releaseAll()
            phase = Phase.IDLE
            _status.value = LinkStatus.Error(appContext.getString(res))
        }
    }

    private fun handleFeedback(pkt: UdpPacket.Feedback, now: Long) {
        lastFeedbackMs = now
        if (pkt.echoTimeMs != 0) {
            val rtt = (now.toInt() - pkt.echoTimeMs).toLong()
            if (rtt in 0L..5000L) rttTracker.record(rtt)
        }
        val rumbleNonZero = pkt.strong != 0 || pkt.weak != 0
        if (pkt.strong != lastRumbleStrong || pkt.weak != lastRumbleWeak || rumbleNonZero) {
            lastRumbleStrong = pkt.strong
            lastRumbleWeak = pkt.weak
            onRumble(pkt.strong / 255f, pkt.weak / 255f)
        }
        if (now - lastStatusPublishMs >= UdpConstants.STATUS_UPDATE_MIN_MS) {
            lastStatusPublishMs = now
            _jitterMs.value = rttTracker.jitterMs
            _status.value = LinkStatus.Connected(name = targetName, rttMs = rttTracker.medianMs)
        }
    }

    private fun pruneBeacons(now: Long): Boolean {
        val (changed, snapshot, isEmpty) = synchronized(pcMap) {
            val before = pcMap.size
            pcMap.entries.removeAll { now - it.value.lastSeenMs > UdpConstants.BEACON_TTL_MS }
            Triple(pcMap.size != before, pcMap.values.toList(), pcMap.isEmpty())
        }
        if (changed) _discoveredPcs.value = snapshot
        return isEmpty
    }
}
