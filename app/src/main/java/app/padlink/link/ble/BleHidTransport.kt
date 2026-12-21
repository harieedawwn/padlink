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
    private val _phyLabel = MutableStateFlow("")
    val phyLabel: StateFlow<String> = _phyLabel.asStateFlow()
    override var onRumble: (strong: Float, weak: Float) -> Unit = { _, _ -> }

    @Volatile var prefer2mPhy: Boolean = true

    private val nameManager = BleAdapterNameManager(appCtx, handler) { name -> onPersistAdapterName(name) }
    private val pacer = BleSendPacer(onCoexWarning = { _coexWarning.value = true })
    private val rumbleStopRunnable = Runnable { onRumble(0f, 0f) }
    private val confirmLogRunnable: Runnable = object : Runnable {
        override fun run() {
            if (!session.canSendInput()) return
            val s = pacer.drainConfirmSummary()
            if (s.count > 0) {
                val phy = _phyLabel.value.ifBlank { "?" }
                ConnectionLog.record("ble_confirm med=${s.medianMs}ms p95=${s.p95Ms}ms n=${s.count} phy=$phy")
            }
            handler.postDelayed(this, CONFIRM_LOG_INTERVAL_MS)
        }
    }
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
        onStopRumble = {
            handler.removeCallbacks(rumbleStopRunnable)
            handler.removeCallbacks(confirmLogRunnable)
            _phyLabel.value = ""
            onRumble(0f, 0f)
        },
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
        onPhyChanged = { dev, tx, rx, st, isUpdate -> handler.post { handlePhyResult(dev, tx, rx, st, isUpdate) } },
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
            handler.removeCallbacks(confirmLogRunnable); _phyLabel.value = ""
            onRumble(0f, 0f); radio.stopAdvertising(); radio.closePriorityClient()
            session.claimedDevice?.let(gattHost::cancelConnection)
            nameManager.restoreIfNeeded(btManager?.adapter, "stop")
            session.reset(); _repairHint.value = false; _bondedPcHint.value = false
            _failureKind.value = BleFailureKind.NONE; _status.value = LinkStatus.Idle
        }
    }

    fun destroy() {
        handler.post {
            wantRunning = false; handler.removeCallbacksAndMessages(null); _phyLabel.value = ""; onRumble(0f, 0f)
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
        _phyLabel.value = ""
        updateConnectedStatus(); radio.requestHighPriorityClient(device)
        if (prefer2mPhy) gattHost.setPreferredPhy2M(device) else gattHost.readPhy(device)
        handler.removeCallbacks(confirmLogRunnable)
        handler.postDelayed(confirmLogRunnable, CONFIRM_LOG_INTERVAL_MS)
        onRadioReady()
        ConnectionLog.record("ble_connected dev=${ConnectionLog.shortMac(device.address)}")
    }

    private fun handlePhyResult(device: BluetoothDevice, txPhy: Int, rxPhy: Int, status: Int, isUpdate: Boolean) {
        val tag = if (isUpdate) "ble_phy_update" else "ble_phy_read"
        val txName = phyName(txPhy)
        val rxName = phyName(rxPhy)
        ConnectionLog.record("$tag dev=${ConnectionLog.shortMac(device.address)} tx=$txName rx=$rxName status=$status")
        if (status == BluetoothGatt.GATT_SUCCESS && session.claimedDevice?.address == device.address) {
            _phyLabel.value = if (txName == rxName) txName else "$txName/$rxName"
        }
    }

    private fun phyName(phy: Int): String = when (phy) {
        BluetoothDevice.PHY_LE_1M -> "1M"
        BluetoothDevice.PHY_LE_2M -> "2M"
        BluetoothDevice.PHY_LE_CODED -> "Coded"
        else -> phy.toString()
    }

    private fun handleBluetoothOff() {
        session.cancelTimers(); handler.removeCallbacks(rumbleStopRunnable); handler.removeCallbacks(confirmLogRunnable)
        _phyLabel.value = ""; onRumble(0f, 0f)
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

    private companion object {
        const val CONFIRM_LOG_INTERVAL_MS = 5_000L
    }
}
