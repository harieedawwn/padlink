package app.padlink.link.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import app.padlink.R
import app.padlink.core.LinkStatus
import app.padlink.core.PadState
import app.padlink.core.PadTransport
import java.util.ArrayDeque
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * BLE LE HID over GATT server presented to Windows as an Xbox Wireless Controller.
 * Coordinates GATT service setup, connection lifecycle, and zero-alloc report sends.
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

    private val _status = MutableStateFlow<LinkStatus>(LinkStatus.Idle)
    override val status: StateFlow<LinkStatus> = _status.asStateFlow()
    private val _failureKind = MutableStateFlow(BleFailureKind.NONE)
    val failureKind: StateFlow<BleFailureKind> = _failureKind.asStateFlow()
    private val _coexWarning = MutableStateFlow(false)
    val coexWarning: StateFlow<Boolean> = _coexWarning.asStateFlow()
    override var onRumble: (strong: Float, weak: Float) -> Unit = { _, _ -> }

    private val pacer = BleSendPacer(onCoexWarning = { _coexWarning.value = true })
    @Volatile private var schema = BleGattSchema()
    @Volatile private var gattServer: BluetoothGattServer? = null
    private val pendingServices = ArrayDeque<BluetoothGattService>()
    private var wantRunning = false
    private var servicesReady = false

    @Volatile private var connectedDevice: BluetoothDevice? = null
    @Volatile private var linkEncrypted = false
    @Volatile private var isPairing = false
    @Volatile private var notificationsEnabled = false
    private var batteryNotifyEnabled = false
    private var lastBatteryPct = -1

    private val restoreCccdRunnable = Runnable { restoreBondedCccd() }
    private val rumbleStopRunnable = Runnable { onRumble(0f, 0f) }

    private val radio = BleRadioHelper(
        appCtx = appCtx,
        handler = handler,
        onAdvertisingStarted = { if (connectedDevice == null && wantRunning) _status.value = LinkStatus.Waiting },
        onNoAdvertiser = { reportNoAdvertiser() },
        onBluetoothOff = { handleBluetoothOff() },
        onBluetoothOn = { if (wantRunning && BlePermissions.hasAll(appCtx)) btManager?.adapter?.let(::openAndBuildServer) },
        onBondStateChanged = ::handleBondState,
        onBatteryChanged = ::notifyBatteryIfChanged,
    )

    private val gattCallback = BleGattCallbackAdapter(
        serverProvider = { gattServer },
        schemaProvider = { schema },
        reportMapBytes = reportMapBytes,
        readBattery = ::readBatteryPercent,
        copyLatestInput = pacer::copyLatestReport,
        isInputNotifyEnabled = { notificationsEnabled },
        isBatteryNotifyEnabled = { batteryNotifyEnabled },
        onServiceAddedResult = { s -> handler.post { if (s == BluetoothGatt.GATT_SUCCESS) addNextService() else reportNoAdvertiser() } },
        onConnectionChanged = ::handleConnectionState,
        onEncryptedAccess = ::markEncryptedIfBonded,
        onInputCccdWrite = ::handleInputCccdWrite,
        onBatteryCccdWrite = { batteryNotifyEnabled = it },
        onRumbleDecoded = ::handleRumble,
        onNotificationComplete = { pacer.onNotificationSent(); onRadioReady() },
    )

    fun dismissCoexWarning() { _coexWarning.value = false }

    @SuppressLint("MissingPermission")
    override fun start() {
        handler.post {
            wantRunning = true; _failureKind.value = BleFailureKind.NONE; radio.registerReceivers()
            if (!BlePermissions.hasAll(appCtx)) { _status.value = LinkStatus.Error(appCtx.getString(R.string.ble_perm_needed)); return@post }
            val adapter = btManager?.adapter
            if (adapter == null || !adapter.isEnabled) {
                _failureKind.value = BleFailureKind.BLUETOOTH_OFF; _status.value = LinkStatus.Error(appCtx.getString(R.string.ble_off_message)); return@post
            }
            if (connectedDevice != null && notificationsEnabled && linkEncrypted) { updateConnectedStatus(); return@post }
            if (gattServer != null && servicesReady) beginAdvertising(adapter) else openAndBuildServer(adapter)
        }
    }

    @SuppressLint("MissingPermission")
    override fun stop() {
        handler.post {
            // lesson 5: keep GATT server open while service lives; disconnect cancels connection and stops advertising.
            wantRunning = false; handler.removeCallbacks(restoreCccdRunnable); handler.removeCallbacks(rumbleStopRunnable)
            onRumble(0f, 0f); radio.stopAdvertising(); radio.closePriorityClient()
            connectedDevice?.let { dev -> if (BlePermissions.hasAll(appCtx)) try { gattServer?.cancelConnection(dev) } catch (_: Throwable) {} }
            resetConnectionState(); _failureKind.value = BleFailureKind.NONE; _status.value = LinkStatus.Idle
        }
    }

    @SuppressLint("MissingPermission")
    fun destroy() {
        handler.post {
            wantRunning = false; handler.removeCallbacksAndMessages(null); onRumble(0f, 0f)
            radio.stopAdvertising(); radio.closePriorityClient()
            try { gattServer?.close() } catch (_: Throwable) {}
            gattServer = null; servicesReady = false; resetConnectionState(); radio.unregisterReceivers(); _status.value = LinkStatus.Idle
        }
    }

    @SuppressLint("MissingPermission")
    override fun send(s: PadState): Boolean {
        val dev = connectedDevice ?: return false
        val server = gattServer ?: return false
        // lesson 3: send nothing until the link is bonded and encrypted.
        if (!notificationsEnabled || !linkEncrypted || isPairing) return false
        if (dev.bondState != BluetoothDevice.BOND_BONDED) return false
        return pacer.trySend(s, server, dev, schema.inputReportChar)
    }

    @SuppressLint("MissingPermission")
    private fun openAndBuildServer(adapter: BluetoothAdapter) {
        if (adapter.bluetoothLeAdvertiser == null) { reportNoAdvertiser(); return }
        try { gattServer?.close() } catch (_: Throwable) {}
        gattServer = null; servicesReady = false; schema = BleGattSchema()
        val server = try { btManager?.openGattServer(appCtx, gattCallback) } catch (_: Throwable) { null }
        if (server == null) { reportNoAdvertiser(); return }
        gattServer = server
        pendingServices.clear()
        pendingServices.addAll(schema.orderedServices())
        addNextService()
    }

    @SuppressLint("MissingPermission")
    private fun addNextService() {
        val server = gattServer ?: return
        val next = pendingServices.pollFirst()
        if (next == null) {
            servicesReady = true
            val adapter = btManager?.adapter
            if (wantRunning && connectedDevice == null && adapter != null && adapter.isEnabled) beginAdvertising(adapter)
            return
        }
        val ok = try { server.addService(next) } catch (_: Throwable) { false }
        if (!ok) reportNoAdvertiser()
    }

    private fun beginAdvertising(adapter: BluetoothAdapter) {
        if (!radio.startAdvertising(adapter, includeName = true)) reportNoAdvertiser()
        else { _failureKind.value = BleFailureKind.NONE; _status.value = LinkStatus.Waiting }
    }

    @SuppressLint("MissingPermission")
    private fun handleConnectionState(device: BluetoothDevice, newState: Int) {
        handler.post {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connectedDevice = device; radio.stopAdvertising()
                linkEncrypted = false; notificationsEnabled = false
                isPairing = device.bondState == BluetoothDevice.BOND_BONDING
                _status.value = LinkStatus.Connecting
                handler.removeCallbacks(restoreCccdRunnable)
                if (device.bondState == BluetoothDevice.BOND_BONDED) {
                    handler.postDelayed(restoreCccdRunnable, BONDED_RESTORE_DELAY_MS)
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED && connectedDevice?.address == device.address) {
                handler.removeCallbacks(restoreCccdRunnable); handler.removeCallbacks(rumbleStopRunnable)
                onRumble(0f, 0f); radio.closePriorityClient(); resetConnectionState()
                val adapter = btManager?.adapter
                if (wantRunning && adapter != null && adapter.isEnabled) beginAdvertising(adapter)
                else _status.value = LinkStatus.Idle
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun markEncryptedIfBonded(device: BluetoothDevice) {
        if (device.bondState == BluetoothDevice.BOND_BONDED) linkEncrypted = true
    }

    @SuppressLint("MissingPermission")
    private fun handleInputCccdWrite(device: BluetoothDevice, enabled: Boolean) {
        handler.post {
            handler.removeCallbacks(restoreCccdRunnable)
            notificationsEnabled = enabled
            if (device.bondState == BluetoothDevice.BOND_BONDED) {
                cccdStore.save(device.address, enabled); linkEncrypted = true; isPairing = false
            }
            if (enabled && linkEncrypted && !isPairing) activateConnectedLink(device)
        }
    }

    private fun handleRumble(strong: Float, weak: Float, durationMs: Int) {
        handler.post {
            handler.removeCallbacks(rumbleStopRunnable)
            if (durationMs <= 0 || (strong <= 0f && weak <= 0f)) {
                onRumble(0f, 0f)
            } else {
                onRumble(strong, weak)
                handler.postDelayed(rumbleStopRunnable, durationMs.toLong())
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun restoreBondedCccd() {
        // lesson 2: Windows doesn't re-enable 2902 on bonded reconnect; restore after 1 s unless pairing starts.
        val dev = connectedDevice ?: return
        if (isPairing || dev.bondState != BluetoothDevice.BOND_BONDED) return
        if (cccdStore.isEnabledOrDefault(dev.address)) {
            notificationsEnabled = true; linkEncrypted = true; activateConnectedLink(dev)
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleBluetoothOff() {
        handler.removeCallbacks(restoreCccdRunnable); handler.removeCallbacks(rumbleStopRunnable)
        onRumble(0f, 0f); radio.stopAdvertising(); radio.closePriorityClient()
        try { gattServer?.close() } catch (_: Throwable) {}
        gattServer = null; servicesReady = false; resetConnectionState()
        if (wantRunning) {
            _failureKind.value = BleFailureKind.BLUETOOTH_OFF
            _status.value = LinkStatus.Error(appCtx.getString(R.string.ble_off_message))
        }
    }

    private fun handleBondState(dev: BluetoothDevice, bond: Int) {
        if (connectedDevice?.address != dev.address) return
        when (bond) {
            BluetoothDevice.BOND_BONDING -> {
                isPairing = true; linkEncrypted = false
                handler.removeCallbacks(restoreCccdRunnable); radio.closePriorityClient()
                _status.value = LinkStatus.Connecting
            }
            BluetoothDevice.BOND_BONDED -> {
                isPairing = false; linkEncrypted = true
                if (notificationsEnabled) activateConnectedLink(dev)
            }
            BluetoothDevice.BOND_NONE -> {
                isPairing = false; linkEncrypted = false; notificationsEnabled = false; radio.closePriorityClient()
            }
        }
    }

    private fun activateConnectedLink(device: BluetoothDevice) {
        updateConnectedStatus(); radio.requestHighPriorityClient(device); onRadioReady()
    }

    @SuppressLint("MissingPermission")
    private fun updateConnectedStatus() {
        val dev = connectedDevice ?: return
        val name = try { dev.name?.takeIf { it.isNotBlank() } } catch (_: Throwable) { null }
            ?: appCtx.getString(R.string.ble_device_fallback)
        _status.value = LinkStatus.Connected(name = name, rttMs = null)
    }

    private fun resetConnectionState() {
        connectedDevice = null; linkEncrypted = false; isPairing = false
        notificationsEnabled = false; batteryNotifyEnabled = false; pacer.resetFlight()
    }

    private fun reportNoAdvertiser() {
        _failureKind.value = BleFailureKind.NO_ADVERTISER
        _status.value = LinkStatus.Error(appCtx.getString(R.string.ble_no_advertiser))
    }

    private fun readBatteryPercent(): Byte =
        (batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 } ?: 100).toByte()

    private fun notifyBatteryIfChanged() {
        val pct = readBatteryPercent().toInt()
        if (pct == lastBatteryPct) return
        lastBatteryPct = pct
        val dev = connectedDevice ?: return
        val server = gattServer ?: return
        if (batteryNotifyEnabled && linkEncrypted && !pacer.isInFlight()) {
            BleSendPacer.notifyChar(server, dev, schema.batteryChar, byteArrayOf(pct.toByte()))
        }
    }

    private companion object { const val BONDED_RESTORE_DELAY_MS = 1000L }
}
