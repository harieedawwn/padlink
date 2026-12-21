package app.padlink.link.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.os.Handler
import app.padlink.core.LinkStatus
import app.padlink.core.PadState
import app.padlink.link.ConnectionLog

/**
 * Manages the single claimed BLE device slot, bond/CCCD state transitions,
 * 15 s unencrypted-link timeout, and bonded-host CCCD restore verification.
 */
internal class BleSessionState(
    private val handler: Handler,
    private val cccdStore: BleCccdStore,
    private val pacer: BleSendPacer,
    private val gattHost: BleGattHost,
    private val radio: BleRadioHelper,
    private val onStatus: (LinkStatus) -> Unit,
    private val onRepairHint: (Boolean) -> Unit,
    private val onBondedPcHint: (Boolean) -> Unit,
    private val onActivated: (BluetoothDevice) -> Unit,
    private val onNeedAdvertise: () -> Unit,
    private val onStopRumble: () -> Unit,
    private val isWantRunning: () -> Boolean,
    private val isBtEnabled: () -> Boolean,
) {
    private val pendingDevices = LinkedHashMap<String, BluetoothDevice>()
    @Volatile var claimedDevice: BluetoothDevice? = null
        private set
    @Volatile var linkEncrypted = false
        private set
    @Volatile var isPairing = false
        private set
    @Volatile var notificationsEnabled = false
        private set
    @Volatile var batteryNotifyEnabled = false
    @Volatile var firstReportLogged = false

    private val restoreCccdRunnable = Runnable { restoreBondedCccd() }
    private val unencryptedTimeoutRunnable = Runnable { handleUnencryptedTimeout() }
    private val bondedPcCheckRunnable = Runnable { checkBondedPc() }

    @SuppressLint("MissingPermission")
    fun canSendInput(dev: BluetoothDevice? = claimedDevice): Boolean =
        dev != null && dev.bondState == BluetoothDevice.BOND_BONDED && linkEncrypted && notificationsEnabled && !isPairing

    fun startWaitingHints() {
        onBondedPcHint(false)
        handler.removeCallbacks(bondedPcCheckRunnable)
        handler.postDelayed(bondedPcCheckRunnable, BONDED_PC_HINT_DELAY_MS)
    }

    @SuppressLint("MissingPermission")
    fun onConnectionState(device: BluetoothDevice, newState: Int) {
        val tag = ConnectionLog.shortMac(device.address)
        if (newState == android.bluetooth.BluetoothProfile.STATE_CONNECTED) {
            ConnectionLog.record("ble_gatt_connect dev=$tag bond=${device.bondState}")
            if (claimedDevice != null && claimedDevice?.address != device.address) return
            pendingDevices[device.address] = device
            if (device.bondState == BluetoothDevice.BOND_BONDED && cccdStore.isSavedEnabled(device.address)) {
                claimSlot(device, "bonded_saved_cccd")
                handler.removeCallbacks(restoreCccdRunnable)
                handler.postDelayed(restoreCccdRunnable, BONDED_RESTORE_DELAY_MS)
            }
        } else if (newState == android.bluetooth.BluetoothProfile.STATE_DISCONNECTED) {
            pendingDevices.remove(device.address)
            ConnectionLog.record("ble_gatt_disconnect dev=$tag")
            if (claimedDevice?.address == device.address) {
                cancelTimers(); onStopRumble(); radio.closePriorityClient(); reset()
                if (isWantRunning() && isBtEnabled()) onNeedAdvertise() else onStatus(LinkStatus.Idle)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun onReportMapRead(device: BluetoothDevice) {
        if (claimedDevice != null && claimedDevice?.address != device.address) return
        ConnectionLog.record("ble_report_map_read dev=${ConnectionLog.shortMac(device.address)} bond=${device.bondState}")
        claimSlot(device, "report_map")
        if (device.bondState == BluetoothDevice.BOND_BONDED) {
            linkEncrypted = true
            if (!notificationsEnabled) {
                handler.removeCallbacks(restoreCccdRunnable)
                handler.postDelayed(restoreCccdRunnable, BONDED_RESTORE_DELAY_MS)
            } else if (canSendInput(device)) activate(device)
        }
    }

    @SuppressLint("MissingPermission")
    fun onEncryptedAccess(device: BluetoothDevice) {
        if (claimedDevice?.address == device.address && device.bondState == BluetoothDevice.BOND_BONDED) {
            linkEncrypted = true
            if (canSendInput(device)) activate(device)
        }
    }

    @SuppressLint("MissingPermission")
    fun onInputCccdWrite(device: BluetoothDevice, enabled: Boolean, currentStatus: LinkStatus) {
        if (claimedDevice != null && claimedDevice?.address != device.address) return
        ConnectionLog.record("ble_cccd_write dev=${ConnectionLog.shortMac(device.address)} enabled=$enabled bond=${device.bondState}")
        claimSlot(device, "input_cccd")
        handler.removeCallbacks(restoreCccdRunnable)
        notificationsEnabled = enabled
        if (!enabled) {
            if (device.bondState == BluetoothDevice.BOND_BONDED) cccdStore.save(device.address, false)
            if (currentStatus is LinkStatus.Connected) {
                onStatus(LinkStatus.Connecting)
                scheduleUnencryptedTimeout()
            }
            return
        }
        if (device.bondState == BluetoothDevice.BOND_BONDED) {
            cccdStore.save(device.address, true)
            isPairing = false
            if (linkEncrypted) activate(device)
            else gattHost.server?.let { srv -> pacer.trySend(PadState(), srv, device, gattHost.schema.inputReportChar) }
        }
    }

    @SuppressLint("MissingPermission")
    fun onNotificationComplete(device: BluetoothDevice, status: Int) {
        val dev = claimedDevice ?: return
        if (dev.address == device.address && status == BluetoothGatt.GATT_SUCCESS &&
            dev.bondState == BluetoothDevice.BOND_BONDED && !isPairing && notificationsEnabled && !linkEncrypted
        ) {
            linkEncrypted = true
            activate(dev)
        }
    }

    @SuppressLint("MissingPermission")
    fun onBondState(dev: BluetoothDevice, bond: Int) {
        val tag = ConnectionLog.shortMac(dev.address)
        ConnectionLog.record("ble_bond dev=$tag state=$bond")
        if (bond == BluetoothDevice.BOND_BONDING || bond == BluetoothDevice.BOND_NONE) {
            cccdStore.clear(dev.address)
            ConnectionLog.record("ble_cccd_cleared dev=$tag bond=$bond")
        }
        if (claimedDevice?.address != dev.address) return
        when (bond) {
            BluetoothDevice.BOND_BONDING -> {
                isPairing = true; linkEncrypted = false; handler.removeCallbacks(restoreCccdRunnable)
                radio.closePriorityClient(); onStatus(LinkStatus.Connecting); scheduleUnencryptedTimeout()
            }
            BluetoothDevice.BOND_BONDED -> {
                isPairing = false; linkEncrypted = true
                if (canSendInput(dev)) activate(dev)
            }
            BluetoothDevice.BOND_NONE -> {
                cancelTimers(); onStopRumble(); radio.closePriorityClient(); gattHost.cancelConnection(dev)
                reset(); onRepairHint(true)
                if (isWantRunning() && isBtEnabled()) onNeedAdvertise() else onStatus(LinkStatus.Idle)
            }
        }
    }

    fun cancelTimers() {
        handler.removeCallbacks(restoreCccdRunnable)
        handler.removeCallbacks(unencryptedTimeoutRunnable)
        handler.removeCallbacks(bondedPcCheckRunnable)
    }

    fun reset() {
        claimedDevice = null; pendingDevices.clear(); linkEncrypted = false; isPairing = false
        notificationsEnabled = false; firstReportLogged = false; batteryNotifyEnabled = false; pacer.resetFlight()
    }

    @SuppressLint("MissingPermission")
    private fun claimSlot(device: BluetoothDevice, reason: String) {
        if (claimedDevice != null) return
        claimedDevice = device; linkEncrypted = false; notificationsEnabled = false; firstReportLogged = false
        isPairing = device.bondState == BluetoothDevice.BOND_BONDING
        radio.stopAdvertising(); handler.removeCallbacks(bondedPcCheckRunnable); onBondedPcHint(false)
        onStatus(LinkStatus.Connecting); scheduleUnencryptedTimeout()
        ConnectionLog.record("ble_slot_claimed dev=${ConnectionLog.shortMac(device.address)} reason=$reason")
    }

    @SuppressLint("MissingPermission")
    private fun restoreBondedCccd() {
        val dev = claimedDevice ?: return
        if (isPairing || dev.bondState != BluetoothDevice.BOND_BONDED || !cccdStore.isSavedEnabled(dev.address)) return
        notificationsEnabled = true
        ConnectionLog.record("ble_cccd_restored dev=${ConnectionLog.shortMac(dev.address)} enc=$linkEncrypted")
        if (linkEncrypted) activate(dev)
        else gattHost.server?.let { srv -> pacer.trySend(PadState(), srv, dev, gattHost.schema.inputReportChar) }
    }

    private fun activate(device: BluetoothDevice) {
        if (!canSendInput(device)) return
        handler.removeCallbacks(unencryptedTimeoutRunnable)
        handler.removeCallbacks(bondedPcCheckRunnable)
        onRepairHint(false); onBondedPcHint(false)
        onActivated(device)
    }

    private fun handleUnencryptedTimeout() {
        val dev = claimedDevice ?: return
        if (canSendInput(dev)) return
        ConnectionLog.record("ble_timeout_unencrypted dev=${ConnectionLog.shortMac(dev.address)}")
        cancelTimers(); radio.closePriorityClient(); gattHost.cancelConnection(dev)
        reset(); onRepairHint(true)
        if (isWantRunning() && isBtEnabled()) onNeedAdvertise()
    }

    private fun checkBondedPc() {
        if (!isWantRunning() || claimedDevice != null) return
        if (radio.hasBondedComputerIfEnabled()) {
            onBondedPcHint(true)
            ConnectionLog.record("ble_wait_20s_bonded_pc")
        }
    }

    private fun scheduleUnencryptedTimeout() {
        handler.removeCallbacks(unencryptedTimeoutRunnable)
        handler.postDelayed(unencryptedTimeoutRunnable, UNENCRYPTED_TIMEOUT_MS)
    }

    private companion object {
        const val BONDED_RESTORE_DELAY_MS = 1000L
        const val UNENCRYPTED_TIMEOUT_MS = 15_000L
        const val BONDED_PC_HINT_DELAY_MS = 20_000L
    }
}
