package app.padlink.link.udp

import android.content.Context
import android.net.Network
import android.os.Build
import android.os.SystemClock
import app.padlink.R
import app.padlink.core.*
import app.padlink.link.ConnectionLog
import app.padlink.link.LatencyTestRecorder
import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * UDP transport for Wi-Fi LAN and USB tethering (same protocol on ports 47800/47801).
 * In Wi-Fi mode binds a fresh unconnected socket to the PC's Wi-Fi Network when enabled;
 * USB tethering and hotspot stay unbound. Never uses bindProcessToNetwork.
 */
class UdpTransport(
    private val appContext: Context,
    private val onConnectedHost: (host: String, port: Int, name: String) -> Unit = { _, _, _ -> },
    private val packetsPerSecProvider: () -> Int = { 0 },
) : PadTransport {
    private enum class Phase { IDLE, DISCOVERING, CONNECTING, CONNECTED }

    private val io = UdpSocketIo()
    private val locks = UdpLocks(appContext)
    private val scanMonitor = WifiScanMonitor(appContext)
    private val rttTracker = RttTracker(20)
    private val dscpProbe = DscpProbe()
    private val pcMap = LinkedHashMap<Pair<Int, String>, DiscoveredPc>()

    private val _status = MutableStateFlow<LinkStatus>(LinkStatus.Idle)
    override val status: StateFlow<LinkStatus> = _status.asStateFlow()
    private val _metrics = MutableStateFlow(LinkMetrics())
    val metrics: StateFlow<LinkMetrics> = _metrics.asStateFlow()
    private val _discoveredPcs = MutableStateFlow<List<DiscoveredPc>>(emptyList())
    val discoveredPcs: StateFlow<List<DiscoveredPc>> = _discoveredPcs.asStateFlow()
    private val _jitterMs = MutableStateFlow<Int?>(null)
    val jitterMs: StateFlow<Int?> = _jitterMs.asStateFlow()
    private val _noBeaconFallback = MutableStateFlow(false)
    val noBeaconFallback: StateFlow<Boolean> = _noBeaconFallback.asStateFlow()
    private val _wifi24Warning = MutableStateFlow(false)
    val wifi24Warning: StateFlow<Boolean> = _wifi24Warning.asStateFlow()
    private val _mode = MutableStateFlow(UdpMode.WIFI)
    val mode: StateFlow<UdpMode> = _mode.asStateFlow()

    override var onRumble: (strong: Float, weak: Float) -> Unit = { _, _ -> }
    @Volatile var wifiBindSocketEnabled: Boolean = false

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
    @Volatile private var pendingReopen = false
    @Volatile private var pendingBindNet: Network? = null

    private var worker: Thread? = null
    private var wifi24WarningShown = false
    private var lastHelloMs = 0L
    private var helloCount = 0
    private var lastFeedbackMs = 0L
    private var lastStatusPublishMs = 0L
    private var lastRttLogMs = 0L
    private var lastRumbleStrong = 0
    private var lastRumbleWeak = 0
    private var lastLossPermille: Int? = null
    private var lastMaxGapMs: Int? = null
    private var discoveryStartedMs = 0L

    fun setClientId(id: Int) { clientId = if (id == 0) 1 else id }
    fun dismissWifi24Warning() { _wifi24Warning.value = false }
    fun isHostOnWifiSubnet(host: String): Boolean = locks.resolveIpv4Literal(host)?.let(locks::isPcOnWifiSubnet) == true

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
        val host = pendingTargetHost
        val initialNet = if (host != null && _mode.value == UdpMode.WIFI && wifiBindSocketEnabled) {
            locks.resolveIpv4Literal(host)?.let(locks::findWifiNetworkForPc)
        } else null
        if (!io.open(initialNet)) {
            ConnectionLog.record("udp_socket_open_fail mode=${_mode.value}")
            _status.value = LinkStatus.Error(appContext.getString(R.string.udp_error_socket))
            return
        }
        scanMonitor.register(); running = true
        if (host != null) beginConnecting(host, pendingTargetPort, pendingTargetName.orEmpty(), skipReopen = true)
        else beginDiscovering(skipReopen = true)
        worker = Thread(::runLoop, "PadLink-Udp").apply { start() }
    }

    override fun stop() {
        val shouldBye = phase == Phase.CONNECTED && activeSession != 0 && targetAddr != null
        if (shouldBye) byePending = true
        running = false
        if (shouldBye) joinWorker()
        phase = Phase.IDLE; byePending = false; pendingReopen = false; pendingBindNet = null
        io.close(); joinWorker(); worker = null; scanMonitor.unregister(); locks.releaseAll(); clearSessionState()
        _discoveredPcs.value = emptyList(); _noBeaconFallback.value = false; _status.value = LinkStatus.Idle
        ConnectionLog.record("udp_stop mode=${_mode.value}")
    }

    private fun joinWorker() { try { worker?.join(150L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() } }

    override fun send(s: PadState): Boolean {
        if (phase != Phase.CONNECTED) return true
        val addr = targetAddr ?: return true; val session = activeSession
        return if (session == 0) true else io.sendState(session, addr, targetPort, s, SystemClock.elapsedRealtime())
    }

    private fun beginDiscovering(skipReopen: Boolean = false) {
        clearSessionState(); phase = Phase.DISCOVERING
        if (!skipReopen && io.isBoundToNetwork) { pendingBindNet = null; pendingReopen = true }
        discoveryStartedMs = SystemClock.elapsedRealtime(); _noBeaconFallback.value = false
        synchronized(pcMap) { pcMap.clear() }
        _discoveredPcs.value = emptyList(); locks.releaseWifi(); locks.acquireMulticast()
        _status.value = LinkStatus.Waiting; ConnectionLog.record("udp_discover_start mode=${_mode.value}")
    }

    private fun beginConnecting(host: String, port: Int, name: String, skipReopen: Boolean = false) {
        val resolved = locks.resolveIpv4Literal(host) ?: run {
            _status.value = LinkStatus.Error(appContext.getString(R.string.udp_error_invalid_ip)); return
        }
        clearSessionState(); targetAddr = resolved; targetPort = port; targetName = name.ifBlank { host }
        if (!skipReopen) {
            val wifiNet = if (_mode.value == UdpMode.WIFI && wifiBindSocketEnabled) locks.findWifiNetworkForPc(resolved) else null
            if (wifiNet != null || io.isBoundToNetwork) { pendingBindNet = wifiNet; pendingReopen = true }
        }
        lastHelloMs = 0L; helloCount = 0; phase = Phase.CONNECTING
        locks.releaseWifi(); locks.acquireMulticast(); _status.value = LinkStatus.Connecting
        ConnectionLog.record("udp_connect_start mode=${_mode.value} port=$port bindWifi=${_mode.value == UdpMode.WIFI && wifiBindSocketEnabled}")
    }

    private fun clearSessionState() {
        activeSession = 0; rttTracker.reset(); dscpProbe.reset(); io.setTrafficClass(UdpConstants.TRAFFIC_CLASS_EF)
        lastLossPermille = null; lastMaxGapMs = null; _jitterMs.value = null; _metrics.value = LinkMetrics()
        if (lastRumbleStrong != 0 || lastRumbleWeak != 0) { lastRumbleStrong = 0; lastRumbleWeak = 0; onRumble(0f, 0f) }
    }

    private fun runLoop() {
        val phoneName = Build.MODEL.orEmpty().ifBlank { appContext.getString(R.string.udp_phone_fallback) }
        var cachedClientId = clientId
        var helloBytes = UdpPacketCodec.encodeHello(cachedClientId, phoneName)
        while (running) {
            if (pendingReopen) {
                val net = pendingBindNet; pendingReopen = false; pendingBindNet = null
                if (!io.reopen(net)) io.open(null)
            }
            val now = SystemClock.elapsedRealtime()
            val addr = targetAddr
            when (phase) {
                Phase.DISCOVERING -> if (pruneBeacons(now) && now - discoveryStartedMs >= UdpConstants.NO_BEACON_FALLBACK_MS) _noBeaconFallback.value = true
                Phase.CONNECTING -> if (addr != null && now - lastHelloMs >= UdpConstants.HELLO_INTERVAL_MS) {
                    val curId = clientId
                    if (curId != cachedClientId) { cachedClientId = curId; helloBytes = UdpPacketCodec.encodeHello(curId, phoneName) }
                    lastHelloMs = now; helloCount++
                    if (helloCount == 1 || helloCount % 10 == 0) ConnectionLog.record("udp_hello mode=${_mode.value} n=$helloCount")
                    io.sendControl(helloBytes, addr, targetPort)
                }
                Phase.CONNECTED -> if (now - lastFeedbackMs >= UdpConstants.FEEDBACK_TIMEOUT_MS) {
                    ConnectionLog.record("udp_feedback_timeout mode=${_mode.value}")
                    if (addr != null) beginConnecting(addr.hostAddress.orEmpty(), targetPort, targetName) else beginDiscovering()
                }
                Phase.IDLE -> {}
            }
            try {
                val msg = io.receive(isConnected = phase == Phase.CONNECTED) ?: continue
                handleIncoming(msg, SystemClock.elapsedRealtime())
            } catch (_: SocketTimeoutException) {
            } catch (_: IOException) { if (!running) break }
        }
        val addr = targetAddr; val session = activeSession
        if (byePending && addr != null && session != 0) {
            ConnectionLog.record("udp_bye_sent mode=${_mode.value}")
            io.sendControl(UdpPacketCodec.encodeBye(session), addr, targetPort)
        }
    }

    private fun handleIncoming(msg: ReceivedDatagram, now: Long) {
        val samePeer = msg.address == targetAddr && msg.port == targetPort
        when (val pkt = msg.packet) {
            is UdpPacket.Beacon -> if (phase == Phase.DISCOVERING) {
                val host = msg.address.hostAddress ?: return
                val (isNew, snapshot) = synchronized(pcMap) {
                    val key = pkt.pcId to host; val fresh = !pcMap.containsKey(key)
                    pcMap[key] = DiscoveredPc(pkt.pcId, pkt.name, host, msg.port, now)
                    fresh to sortedBeaconsLocked()
                }
                if (isNew) ConnectionLog.record("udp_beacon mode=${_mode.value} onWifiSubnet=${locks.isPcOnWifiSubnet(msg.address)}")
                _noBeaconFallback.value = false; _discoveredPcs.value = snapshot
            }
            is UdpPacket.Welcome -> if (phase == Phase.CONNECTING && samePeer) handleWelcome(pkt, now)
            is UdpPacket.Feedback -> if (phase == Phase.CONNECTED && pkt.session == activeSession && samePeer) handleFeedback(pkt, now)
            is UdpPacket.Stats -> if (phase == Phase.CONNECTED && pkt.session == activeSession && samePeer) {
                LatencyTestRecorder.recordPcStats(pkt.gapsOver30Ms, pkt.pcScans, pkt.gapsInScan)
            }
            is UdpPacket.Bye -> if (phase == Phase.CONNECTED && pkt.session == activeSession && samePeer) {
                ConnectionLog.record("udp_bye_recv mode=${_mode.value}"); beginDiscovering()
            }
            is UdpPacket.Hello, is UdpPacket.State -> {}
        }
    }

    private fun handleWelcome(pkt: UdpPacket.Welcome, now: Long) {
        ConnectionLog.record("udp_welcome mode=${_mode.value} slot=${pkt.slot} status=${pkt.status}")
        if (pkt.status == UdpConstants.WELCOME_OK && pkt.slot in 1..4) {
            activeSession = pkt.session; lastFeedbackMs = now; lastStatusPublishMs = 0L; lastRttLogMs = now
            dscpProbe.reset(); io.setTrafficClass(UdpConstants.TRAFFIC_CLASS_EF)
            phase = Phase.CONNECTED; locks.releaseMulticast()
            val isWifi = _mode.value == UdpMode.WIFI
            locks.acquireLowLatencyIfWifi(isWifiMode = isWifi, targetAddr = targetAddr)
            if (isWifi) checkWifi24GhzWarning(targetAddr)
            _status.value = LinkStatus.Connected(name = targetName, rttMs = null)
            onConnectedHost(targetAddr?.hostAddress.orEmpty(), targetPort, targetName)
        } else {
            val res = when (pkt.status) {
                UdpConstants.WELCOME_FULL -> R.string.udp_error_full
                UdpConstants.WELCOME_DRIVER_MISSING -> R.string.udp_error_driver_missing
                else -> R.string.udp_error_driver_error
            }
            locks.releaseAll(); phase = Phase.IDLE; _status.value = LinkStatus.Error(appContext.getString(res))
        }
    }

    private fun checkWifi24GhzWarning(addr: InetAddress?) {
        val net = locks.findWifiNetworkForPc(addr) ?: return
        val freq = locks.readWifiFrequencyMhz(net)
        ConnectionLog.record("udp_wifi_freq mhz=${freq ?: -1}")
        if (!wifi24WarningShown && locks.is24Ghz(freq)) { wifi24WarningShown = true; _wifi24Warning.value = true }
    }

    private fun handleFeedback(pkt: UdpPacket.Feedback, now: Long) {
        lastFeedbackMs = now; lastLossPermille = pkt.lossPermille; lastMaxGapMs = pkt.maxGapMs
        LatencyTestRecorder.recordLossPermille(pkt.lossPermille)
        if (pkt.echoTimeMs != 0) {
            val rtt = (now.toInt() - pkt.echoTimeMs).toLong()
            if (rtt in 0L..5000L) {
                rttTracker.record(rtt); LatencyTestRecorder.recordRtt(rtt)
                dscpProbe.onSample(rtt, rttTracker.p95Ms ?: rtt.toInt(), now)?.let { action ->
                    val ok = io.setTrafficClass(action.trafficClass)
                    ConnectionLog.record("udp_dscp tc=0x${action.trafficClass.toString(16)} ok=$ok done=${action.finished} efP95=${action.efP95} cs4P95=${action.cs4P95} zP95=${action.zeroP95}")
                }
            }
        }
        val rumbleNonZero = pkt.strong != 0 || pkt.weak != 0
        if (pkt.strong != lastRumbleStrong || pkt.weak != lastRumbleWeak || rumbleNonZero) {
            lastRumbleStrong = pkt.strong; lastRumbleWeak = pkt.weak; onRumble(pkt.strong / 255f, pkt.weak / 255f)
        }
        val pps = packetsPerSecProvider()
        if (now - lastStatusPublishMs >= UdpConstants.STATUS_UPDATE_MIN_MS) {
            lastStatusPublishMs = now; _jitterMs.value = rttTracker.jitterMs
            _metrics.value = LinkMetrics(rttTracker.medianMs, rttTracker.p95Ms, rttTracker.jitterMs, pps, lastLossPermille, lastMaxGapMs)
            _status.value = LinkStatus.Connected(name = targetName, rttMs = rttTracker.medianMs)
        }
        if (now - lastRttLogMs >= UdpConstants.RTT_LOG_INTERVAL_MS) {
            lastRttLogMs = now
            ConnectionLog.record("udp_rtt med=${rttTracker.medianMs} p95=${rttTracker.p95Ms} jit=${rttTracker.jitterMs} pps=$pps loss=${lastLossPermille}‰ maxGap=${lastMaxGapMs}ms tc=0x${dscpProbe.currentTrafficClass.toString(16)}")
        }
    }

    private fun sortedBeaconsLocked(): List<DiscoveredPc> {
        val preferUsb = _mode.value == UdpMode.USB
        return pcMap.values.sortedBy { pc ->
            val onWifi = locks.resolveIpv4Literal(pc.host)?.let(locks::isPcOnWifiSubnet) == true
            if (preferUsb) (if (onWifi) 1 else 0) else (if (onWifi) 0 else 1)
        }
    }

    private fun pruneBeacons(now: Long): Boolean {
        val (changed, snapshot, isEmpty) = synchronized(pcMap) {
            val before = pcMap.size
            pcMap.entries.removeAll { now - it.value.lastSeenMs > UdpConstants.BEACON_TTL_MS }
            Triple(pcMap.size != before, sortedBeaconsLocked(), pcMap.isEmpty())
        }
        if (changed) _discoveredPcs.value = snapshot
        return isEmpty
    }
}
