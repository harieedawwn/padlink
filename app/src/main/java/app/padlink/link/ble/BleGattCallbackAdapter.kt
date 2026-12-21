package app.padlink.link.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import app.padlink.core.HidReportEncoder

/**
 * Handles GATT server read/write/descriptor callbacks, long reads from offset,
 * and rumble output decoding for [BleHidTransport].
 */
internal class BleGattCallbackAdapter(
    private val serverProvider: () -> BluetoothGattServer?,
    private val schemaProvider: () -> BleGattSchema,
    private val reportMapBytes: ByteArray,
    private val readBattery: () -> Byte,
    private val copyLatestInput: () -> ByteArray,
    private val isInputNotifyEnabled: () -> Boolean,
    private val isBatteryNotifyEnabled: () -> Boolean,
    private val onServiceAddedResult: (Int) -> Unit,
    private val onConnectionChanged: (BluetoothDevice, Int) -> Unit,
    private val onEncryptedAccess: (BluetoothDevice) -> Unit,
    private val onReportMapRead: (BluetoothDevice) -> Unit,
    private val onInputCccdWrite: (BluetoothDevice, Boolean) -> Unit,
    private val onBatteryCccdWrite: (Boolean) -> Unit,
    private val onRumbleDecoded: (strong: Float, weak: Float, durationMs: Int) -> Unit,
    private val onNotificationComplete: (BluetoothDevice, Int) -> Unit,
    private val onPhyChanged: (BluetoothDevice, Int, Int, Int, Boolean) -> Unit = { _, _, _, _, _ -> },
) : BluetoothGattServerCallback() {
    private var protocolMode = byteArrayOf(0x01)
    private val lastOutputBuf = ByteArray(8)

    override fun onServiceAdded(status: Int, service: BluetoothGattService) {
        onServiceAddedResult(status)
    }

    override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
        onConnectionChanged(device, newState)
    }

    @SuppressLint("MissingPermission")
    override fun onCharacteristicReadRequest(
        device: BluetoothDevice,
        requestId: Int,
        offset: Int,
        characteristic: BluetoothGattCharacteristic,
    ) {
        val schema = schemaProvider()
        if (characteristic === schema.reportMapChar) {
            onReportMapRead(device)
        } else if (characteristic === schema.hidInfoChar ||
            characteristic === schema.inputReportChar || characteristic === schema.outputReportChar
        ) {
            onEncryptedAccess(device)
        }
        val bytes = when {
            characteristic === schema.pnpIdChar -> BleUuids.PNP_ID_BYTES
            characteristic === schema.manufacturerChar -> BleUuids.MANUFACTURER_BYTES
            characteristic === schema.batteryChar -> byteArrayOf(readBattery())
            characteristic === schema.hidInfoChar -> BleUuids.HID_INFO_BYTES
            characteristic === schema.reportMapChar -> reportMapBytes
            characteristic === schema.protocolModeChar -> protocolMode
            characteristic === schema.inputReportChar -> copyLatestInput()
            characteristic === schema.outputReportChar -> lastOutputBuf
            else -> {
                serverProvider()?.sendResponse(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, offset, null)
                return
            }
        }
        sendOffsetResponse(device, requestId, offset, bytes)
    }

    @SuppressLint("MissingPermission")
    override fun onCharacteristicWriteRequest(
        device: BluetoothDevice,
        requestId: Int,
        characteristic: BluetoothGattCharacteristic,
        preparedWrite: Boolean,
        responseNeeded: Boolean,
        offset: Int,
        value: ByteArray?,
    ) {
        val schema = schemaProvider()
        val data = value ?: ByteArray(0)
        when {
            characteristic === schema.controlPointChar -> onEncryptedAccess(device)
            characteristic === schema.protocolModeChar -> {
                if (data.isNotEmpty()) protocolMode = byteArrayOf(data[0])
            }
            characteristic === schema.outputReportChar -> {
                onEncryptedAccess(device)
                if (data.size <= lastOutputBuf.size) data.copyInto(lastOutputBuf, 0, 0, data.size)
                HidReportEncoder.decodeRumble(data)?.let { cmd ->
                    onRumbleDecoded(cmd.strong, cmd.weak, cmd.durationMs)
                }
            }
        }
        if (responseNeeded) {
            serverProvider()?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, null)
        }
    }

    @SuppressLint("MissingPermission")
    override fun onDescriptorReadRequest(
        device: BluetoothDevice,
        requestId: Int,
        offset: Int,
        descriptor: BluetoothGattDescriptor,
    ) {
        val schema = schemaProvider()
        val bytes = when {
            descriptor === schema.inputReportRef -> BleUuids.REPORT_REF_INPUT_1
            descriptor === schema.outputReportRef -> BleUuids.REPORT_REF_OUTPUT_3
            descriptor === schema.inputCccd ->
                if (isInputNotifyEnabled()) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            descriptor === schema.batteryCccd ->
                if (isBatteryNotifyEnabled()) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            else -> BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
        }
        sendOffsetResponse(device, requestId, offset, bytes)
    }

    @SuppressLint("MissingPermission")
    override fun onDescriptorWriteRequest(
        device: BluetoothDevice,
        requestId: Int,
        descriptor: BluetoothGattDescriptor,
        preparedWrite: Boolean,
        responseNeeded: Boolean,
        offset: Int,
        value: ByteArray?,
    ) {
        val schema = schemaProvider()
        val enabled = value != null && value.isNotEmpty() && ((value[0].toInt() and 0x01) != 0)
        when {
            descriptor === schema.inputCccd -> onInputCccdWrite(device, enabled)
            descriptor === schema.batteryCccd -> onBatteryCccdWrite(enabled)
        }
        if (responseNeeded) {
            serverProvider()?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, null)
        }
    }

    override fun onNotificationSent(device: BluetoothDevice, status: Int) {
        onNotificationComplete(device, status)
    }

    override fun onPhyUpdate(device: BluetoothDevice, txPhy: Int, rxPhy: Int, status: Int) {
        onPhyChanged(device, txPhy, rxPhy, status, true)
    }

    override fun onPhyRead(device: BluetoothDevice, txPhy: Int, rxPhy: Int, status: Int) {
        onPhyChanged(device, txPhy, rxPhy, status, false)
    }

    @SuppressLint("MissingPermission")
    private fun sendOffsetResponse(device: BluetoothDevice, requestId: Int, offset: Int, fullBytes: ByteArray) {
        val server = serverProvider() ?: return
        if (offset < 0 || offset > fullBytes.size) {
            server.sendResponse(device, requestId, BluetoothGatt.GATT_INVALID_OFFSET, offset, null)
            return
        }
        val slice = if (offset == 0) fullBytes else fullBytes.copyOfRange(offset, fullBytes.size)
        server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
    }
}
