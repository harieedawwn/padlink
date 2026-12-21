package app.padlink.link.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import app.padlink.R
import app.padlink.core.LinkStatus
import app.padlink.core.PadState
import app.padlink.core.PadTransport
import app.padlink.link.ConnectionLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * BLE LE HID over GATT server presented to Windows as an Xbox Wireless Controller.
 * Coordinates adapter naming, GATT host, session state machine, and zero-alloc report sends.
 */
class BleHidTransport(
    context: Context,
    private val onRadioReady: () -> Unit,
) : PadTransport {
    private val appCtx = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val cccdStore = BleCccdStore(appCtx)
    private val reportMapBytes: ByteArray = BleUuids.loadReportMap(appCtx.assets)
    private val btManager = appCtx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val batteryManager = appCtx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager

    var onPersistAdapterName: (String) -> Unit = {}

    private val _status = MutableStateFlow<LinkStatus>(LinkStatus.Idle)
    override val status: StateFlow<LinkStatus> = _status.asStateFlow()
    private val _failureKind = MutableStateFlow(BleFailureKind.NONE)
    val failureKind: StateFlow<BleFailureKind> = _failureKind.asStateFlow()
    private val _coexWarning = MutableStateFlow(false)
    val coexWarning: StateFlow<Boolean> = _coexWarning.asStateFlow()
    private val _repairHint = MutableStateFlow(false)
    val repairHint: StateFlow<Boolean> = _repairHint.asStateFlow()
    private val _bondedPcHint = MutableStateFlow(false)
    val bondedPcHint: StateFlow<Boolean> = _bondedPcHint.asStateFlow()
    override var onRumble: (strong: Float, weak: Float) -> Unit = { _, _ -> }

    private val nameManager = BleAdapterNameManager(appCtx, handler) { name -> onPersistAdapterName(name) }
    private val pacer = BleSendPacer(onCoexWarning = { _coexWarning.value = true })
    private val rumbleStopRunnable = Runnable { onRumble(0f, 0f) }
    private var wantRunning = false

    private val gattHost: BleGattHost = BleGattHost(
        appCtx, btManager, batteryManager,
        onServicesReady = {
            val adapter = btManager?.adapter
            if (wantRunning && session.claimedDevice == null && adapter != null && adapter.isEnabled) beginAdvertising(adapter)
        },
        onServerFailure = ::reportNoAdvertiser,
    )

    private val radio: BleRadioHelper = BleRadioHelper(
        appCtx = appCtx, handler = handler,
        onAdvertisingStarted = { if (session.claimedDevice == null && wantRunning) _status.value = LinkStatus.Waiting },
        onNoAdvertiser = ::reportNoAdvertiser,
        onBluetoothOff = ::handleBluetoothOff,
        onBluetoothOn = {
            if (wantRunning && BlePermissions.hasAll(appCtx)) {
                btManager?.adapter?.let { gattHost.openAndBuild(it, gattCallback) }
            } else {
                nameManager.restoreIfNeeded(btManager?.adapter, "bt_on_idle")
            }
        },
        onBondStateChanged = { dev, bond -> session.onBondState(dev, bond) },
        onBatteryChanged = {
            gattHost.notifyBatteryIfChanged(session.claimedDevice, session.batteryNotifyEnabled, session.linkEncrypted, pacer.isInFlight())
        },
        onLocalNameChanged = { name -> nameManager.onLocalNameChanged(name) },
    )

    private val session: BleSessionState = BleSessionState(
        handler = handler, cccdStore = cccdStore, pacer = pacer, gattHost = gattHost, radio = radio,
        onStatus = { _status.value = it },
        onRepairHint = { _repairHint.value = it },
        onBondedPcHint = { _bondedPcHint.value = it },
        onActivated = ::activateConnectedLink,
        onNeedAdvertise = { btManager?.adapter?.takeIf { it.isEnabled }?.let(::beginAdvertising) },
        onStopRumble = { handler.removeCallbacks(rumbleStopRunnable); onRumble(0f, 0f) },
        isWantRunning = { wantRunning },
        isBtEnabled = { btManager?.adapter?.isEnabled == true },
    )

    private val gattCallback: BleGattCallbackAdapter = BleGattCallbackAdapter(
        serverProvider = { gattHost.server }, schemaProvider = { gattHost.schema }, reportMapBytes = reportMapBytes,
        readBattery = gattHost::readBatteryPercent, copyLatestInput = pacer::copyLatestReport,
        isInputNotifyEnabled = { session.notificationsEnabled }, isBatteryNotifyEnabled = { session.batteryNotifyEnabled },
        onServiceAddedResult = { s -> handler.post { if (s == BluetoothGatt.GATT_SUCCESS) gattHost.addNextService() else reportNoAdvertiser() } },
        onConnectionChanged = { dev, st -> handler.post { session.onConnectionState(dev, st) } },
        onEncryptedAccess = { dev -> handler.post { session.onEncryptedAccess(dev) } },
        onReportMapRead = { dev -> handler.post { session.onReportMapRead(dev) } },
        onInputCccdWrite = { dev, en -> handler.post { session.onInputCccdWrite(dev, en, _status.value) } },
        onBatteryCccdWrite = { session.batteryNotifyEnabled = it },
        onRumbleDecoded = ::handleRumble,
        onNotificationComplete = { dev, st -> pacer.onNotificationSent(); onRadioReady(); handler.post { session.onNotificationComplete(dev, st) } },
    )

    fun dismissCoexWarning() { _coexWarning.value = false }
    fun restoreStaleAdapterName(settingsSavedName: String) {
        handler.post { nameManager.restoreStaleOnStartup(btManager?.adapter, settingsSavedName, wantRunning) }
    }

    @SuppressLint("MissingPermission")
    override fun start() {
        handler.post {
            wantRunning = true; _failureKind.value = BleFailureKind.NONE; _repairHint.value = false
            _bondedPcHint.value = false; radio.registerReceivers()
            if (!BlePermissions.hasAll(appCtx)) { _status.value = LinkStatus.Error(appCtx.getString(R.string.ble_perm_needed)); return@post }
            val adapter = btManager?.adapter
            if (adapter == null || !adapter.isEnabled) {
                _failureKind.value = BleFailureKind.BLUETOOTH_OFF; _status.value = LinkStatus.Error(appCtx.getString(R.string.ble_off_message)); return@post
            }
            if (session.canSendInput()) { updateConnectedStatus(); return@post }
            if (gattHost.server != null && gattHost.servicesReady) beginAdvertising(adapter) else gattHost.openAndBuild(adapter, gattCallback)
        }
    }

    override fun stop() {
        handler.post {
            // lesson 5: keep GATT server open while service lives; disconnect cancels connection and stops advertising.
            wantRunning = false; session.cancelTimers(); handler.removeCallbacks(rumbleStopRunnable)
            onRumble(0f, 0f); radio.stopAdvertising(); radio.closePriorityClient()
            session.claimedDevice?.let(gattHost::cancelConnection)
            nameManager.restoreIfNeeded(btManager?.adapter, "stop")
            session.reset(); _repairHint.value = false; _bondedPcHint.value = false
            _failureKind.value = BleFailureKind.NONE; _status.value = LinkStatus.Idle
        }
    }

    fun destroy() {
        handler.post {
            wantRunning = false; handler.removeCallbacksAndMessages(null); onRumble(0f, 0f)
            radio.stopAdvertising(); radio.closePriorityClient()
            nameManager.restoreIfNeeded(btManager?.adapter, "destroy")
            gattHost.close(); session.reset(); radio.unregisterReceivers(); _status.value = LinkStatus.Idle
        }
    }

    override fun send(s: PadState): Boolean {
        val dev = session.claimedDevice ?: return false
        val server = gattHost.server ?: return false
        if (!session.canSendInput(dev)) return false
        val ok = pacer.trySend(s, server, dev, gattHost.schema.inputReportChar)
        if (ok && !session.firstReportLogged) {
            session.firstReportLogged = true
            handler.post { ConnectionLog.record("ble_first_report_sent dev=${ConnectionLog.shortMac(dev.address)}") }
        }
        return ok
    }

    private fun beginAdvertising(adapter: BluetoothAdapter) {
        _failureKind.value = BleFailureKind.NONE; _status.value = LinkStatus.Waiting
        session.startWaitingHints()
        nameManager.prepareForAdvertising(adapter) {
            if (!wantRunning || session.claimedDevice != null || !adapter.isEnabled) return@prepareForAdvertising
            if (!radio.startAdvertising(adapter, includeName = true)) reportNoAdvertiser()
        }
    }

    private fun activateConnectedLink(device: BluetoothDevice) {
        nameManager.restoreIfNeeded(btManager?.adapter, "connected")
        updateConnectedStatus(); radio.requestHighPriorityClient(device); onRadioReady()
        ConnectionLog.record("ble_connected dev=${ConnectionLog.shortMac(device.address)}")
    }

    private fun handleBluetoothOff() {
        session.cancelTimers(); handler.removeCallbacks(rumbleStopRunnable); onRumble(0f, 0f)
        radio.stopAdvertising(); radio.closePriorityClient(); gattHost.close(); session.reset()
        if (wantRunning) { _failureKind.value = BleFailureKind.BLUETOOTH_OFF; _status.value = LinkStatus.Error(appCtx.getString(R.string.ble_off_message)) }
    }

    private fun handleRumble(strong: Float, weak: Float, durationMs: Int) {
        handler.post {
            handler.removeCallbacks(rumbleStopRunnable)
            if (durationMs <= 0 || (strong <= 0f && weak <= 0f)) onRumble(0f, 0f)
            else { onRumble(strong, weak); handler.postDelayed(rumbleStopRunnable, durationMs.toLong()) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun updateConnectedStatus() {
        val dev = session.claimedDevice ?: return
        val name = try { dev.name?.takeIf { it.isNotBlank() } } catch (_: Throwable) { null } ?: appCtx.getString(R.string.ble_device_fallback)
        _status.value = LinkStatus.Connected(name = name, rttMs = null)
    }

    private fun reportNoAdvertiser() {
        nameManager.restoreIfNeeded(btManager?.adapter, "no_advertiser")
        _failureKind.value = BleFailureKind.NO_ADVERTISER
        _status.value = LinkStatus.Error(appCtx.getString(R.string.ble_no_advertiser))
    }
}
