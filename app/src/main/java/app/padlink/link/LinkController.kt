package app.padlink.link

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import app.padlink.core.DiscoveredPc
import app.padlink.core.LinkMetrics
import app.padlink.core.LinkStatus
import app.padlink.data.AppSettings
import app.padlink.haptics.PadHaptics
import app.padlink.link.ble.BleFailureKind
import app.padlink.link.ble.BleHidTransport
import app.padlink.link.ble.BlePermissions
import app.padlink.link.udp.UdpConstants
import app.padlink.link.udp.UdpMode
import app.padlink.link.udp.UdpTransport
import java.security.SecureRandom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class LinkMode {
    NONE,
    BLE,
    WIFI,
    USB,
}

/**
 * Shared link controller owning ReportPump, PadHaptics, BLE and UDP transports.
 * PadView submits directly to [pump] without touching Compose state.
 */
object LinkController {
    private var initialized = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var pump: ReportPump
        private set
    lateinit var haptics: PadHaptics
        private set
    lateinit var ble: BleHidTransport
        private set
    lateinit var udp: UdpTransport
        private set

    private val _mode = MutableStateFlow(LinkMode.NONE)
    val mode: StateFlow<LinkMode> = _mode.asStateFlow()

    private val _status = MutableStateFlow<LinkStatus>(LinkStatus.Idle)
    val status: StateFlow<LinkStatus> = _status.asStateFlow()

    val bleFailureKind: StateFlow<BleFailureKind> get() = ble.failureKind
    val bleCoexWarning: StateFlow<Boolean> get() = ble.coexWarning
    val bleRepairHint: StateFlow<Boolean> get() = ble.repairHint
    val bleBondedPcHint: StateFlow<Boolean> get() = ble.bondedPcHint
    val blePhyLabel: StateFlow<String> get() = ble.phyLabel
    val discoveredPcs: StateFlow<List<DiscoveredPc>> get() = udp.discoveredPcs
    val udpJitterMs: StateFlow<Int?> get() = udp.jitterMs
    val udpMetrics: StateFlow<LinkMetrics> get() = udp.metrics
    val udpNoBeaconFallback: StateFlow<Boolean> get() = udp.noBeaconFallback
    val wifi24Warning: StateFlow<Boolean> get() = udp.wifi24Warning

    var onSaveClientId: (Int) -> Unit = {}
    var onSaveLastHost: (String) -> Unit = {}
    var onSaveBtAdapterName: (String) -> Unit = {}

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appCtx = context.applicationContext
            pump = ReportPump()
            haptics = PadHaptics(appCtx)
            ble = BleHidTransport(appCtx, onRadioReady = { pump.notifyRadioReady() })
            ble.onPersistAdapterName = { name -> onSaveBtAdapterName(name) }
            ble.onRumble = { strong, weak -> haptics.setRumble(strong, weak) }
            udp = UdpTransport(
                appContext = appCtx,
                onConnectedHost = { host, port, _ ->
                    if (host.isNotBlank()) {
                        val value = if (port == UdpConstants.PC_PORT) host else "$host:$port"
                        onSaveLastHost(value)
                    }
                },
                packetsPerSecProvider = { pump.packetsPerSec() },
            )
            udp.onRumble = { strong, weak -> haptics.setRumble(strong, weak) }
            scope.launch {
                ble.status.collect { s ->
                    if (_mode.value == LinkMode.BLE) _status.value = s
                }
            }
            scope.launch {
                udp.status.collect { s ->
                    if (_mode.value == LinkMode.WIFI || _mode.value == LinkMode.USB) {
                        _status.value = s
                    }
                }
            }
            initialized = true
        }
    }

    fun applySettings(settings: AppSettings) {
        if (!initialized) return
        haptics.touchStrength = settings.effectiveTouchHaptics()
        haptics.rumbleEnabled = settings.gameRumble
        if (!settings.gameRumble) {
            haptics.cancelRumble()
        }
        val cid = settings.clientId
        if (cid == 0) {
            val generated = generateClientId()
            udp.setClientId(generated)
            onSaveClientId(generated)
        } else {
            udp.setClientId(cid)
        }
        pump.applyTuning(
            bleFastDispatch = settings.advBleFastDispatch,
            udpFastKeepAlive = settings.advUdpFastKeepAlive,
        )
        ble.prefer2mPhy = settings.advBle2mPhy
        udp.wifiBindSocketEnabled = settings.advWifiBindSocket
    }

    fun setPlayScreenActive(active: Boolean) {
        if (!initialized) return
        pump.setPlayScreen(active)
        if (!active) {
            pump.submitNeutral()
        }
    }

    fun submitNeutralSafe() {
        if (initialized) pump.submitNeutral()
    }

    fun startBluetooth(context: Context) {
        ensureInitialized(context)
        if (!BlePermissions.hasAll(context)) {
            _mode.value = LinkMode.BLE
            ble.start()
            return
        }
        val intent = Intent(context, LinkService::class.java).apply {
            action = LinkService.ACTION_START_BLE
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun startUdpDiscovery(context: Context, udpMode: UdpMode) {
        ensureInitialized(context)
        val intent = Intent(context, LinkService::class.java).apply {
            action = LinkService.ACTION_START_UDP
            putExtra(LinkService.EXTRA_UDP_MODE, udpMode.name)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun connectUdp(context: Context, host: String, port: Int, name: String, udpMode: UdpMode) {
        ensureInitialized(context)
        val intent = Intent(context, LinkService::class.java).apply {
            action = LinkService.ACTION_CONNECT_UDP
            putExtra(LinkService.EXTRA_UDP_MODE, udpMode.name)
            putExtra(LinkService.EXTRA_UDP_HOST, host)
            putExtra(LinkService.EXTRA_UDP_PORT, port)
            putExtra(LinkService.EXTRA_UDP_NAME, name)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun disconnect(context: Context) {
        if (!initialized) return
        pump.submitNeutral()
        haptics.cancelRumble()
        val intent = Intent(context, LinkService::class.java).apply {
            action = LinkService.ACTION_DISCONNECT
        }
        try {
            context.startService(intent)
        } catch (_: Throwable) {
            stopAllTransports()
        }
    }

    fun dismissCoexWarning() {
        if (initialized) ble.dismissCoexWarning()
    }

    fun dismissWifi24Warning() {
        if (initialized) udp.dismissWifi24Warning()
    }

    fun currentPacketsPerSec(): Int = if (initialized) pump.packetsPerSec() else 0

    fun isHostOnWifiSubnet(host: String): Boolean = initialized && udp.isHostOnWifiSubnet(host)

    fun restoreStaleBleNameIfNeeded(savedName: String) {
        if (initialized) ble.restoreStaleAdapterName(savedName)
    }

    fun formatConnectionLog(context: Context): String = ConnectionLog.formatReport(context)

    internal fun attachBleToPump() {
        udp.stop()
        _mode.value = LinkMode.BLE
        pump.start()
        pump.setTransport(ble, isUdp = false)
        _status.value = ble.status.value
    }

    internal fun attachUdpToPump(udpMode: UdpMode) {
        ble.stop()
        _mode.value = if (udpMode == UdpMode.USB) LinkMode.USB else LinkMode.WIFI
        pump.start()
        pump.setTransport(udp, isUdp = true)
        _status.value = udp.status.value
    }

    internal fun stopAllTransports() {
        pump.setTransport(null, isUdp = false)
        ble.stop()
        udp.stop()
        _mode.value = LinkMode.NONE
        _status.value = LinkStatus.Idle
    }

    internal fun shutdownAll() {
        if (!initialized) return
        stopAllTransports()
        pump.stop()
        haptics.cancelRumble()
        haptics.shutdown()
        ble.destroy()
    }

    private fun generateClientId(): Int {
        val v = SecureRandom().nextInt()
        return if (v == 0) 1 else v
    }
}
