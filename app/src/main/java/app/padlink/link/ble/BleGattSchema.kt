package app.padlink.link.ble

import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService

/**
 * Builds the three BLE GATT services (180A Device Info, 180F Battery, 1812 HID)
 * and keeps direct references to both 2A4D characteristics (input vs output) so
 * callbacks never confuse them by UUID.
 */
class BleGattSchema {
    val pnpIdChar = BluetoothGattCharacteristic(
        BleUuids.CHAR_PNP_ID,
        BluetoothGattCharacteristic.PROPERTY_READ,
        BluetoothGattCharacteristic.PERMISSION_READ,
    )

    val manufacturerChar = BluetoothGattCharacteristic(
        BleUuids.CHAR_MANUFACTURER,
        BluetoothGattCharacteristic.PROPERTY_READ,
        BluetoothGattCharacteristic.PERMISSION_READ,
    )

    val batteryCccd = BluetoothGattDescriptor(
        BleUuids.DESC_CCCD,
        BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
    )

    val batteryChar = BluetoothGattCharacteristic(
        BleUuids.CHAR_BATTERY_LEVEL,
        BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
        BluetoothGattCharacteristic.PERMISSION_READ,
    ).apply {
        addDescriptor(batteryCccd)
    }

    val hidInfoChar = BluetoothGattCharacteristic(
        BleUuids.CHAR_HID_INFO,
        BluetoothGattCharacteristic.PROPERTY_READ,
        BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED,
    )

    val reportMapChar = BluetoothGattCharacteristic(
        BleUuids.CHAR_REPORT_MAP,
        BluetoothGattCharacteristic.PROPERTY_READ,
        BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED,
    )

    val controlPointChar = BluetoothGattCharacteristic(
        BleUuids.CHAR_HID_CONTROL_POINT,
        BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
        BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED,
    )

    val protocolModeChar = BluetoothGattCharacteristic(
        BleUuids.CHAR_PROTOCOL_MODE,
        BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
        BluetoothGattCharacteristic.PERMISSION_READ or BluetoothGattCharacteristic.PERMISSION_WRITE,
    )

    val inputCccd = BluetoothGattDescriptor(
        BleUuids.DESC_CCCD,
        BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
    )

    val inputReportRef = BluetoothGattDescriptor(
        BleUuids.DESC_REPORT_REF,
        BluetoothGattDescriptor.PERMISSION_READ,
    )

    val inputReportChar = BluetoothGattCharacteristic(
        BleUuids.CHAR_REPORT,
        BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
        BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED,
    ).apply {
        addDescriptor(inputCccd)
        addDescriptor(inputReportRef)
    }

    val outputReportRef = BluetoothGattDescriptor(
        BleUuids.DESC_REPORT_REF,
        BluetoothGattDescriptor.PERMISSION_READ,
    )

    val outputReportChar = BluetoothGattCharacteristic(
        BleUuids.CHAR_REPORT,
        BluetoothGattCharacteristic.PROPERTY_READ or
            BluetoothGattCharacteristic.PROPERTY_WRITE or
            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
        BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED or
            BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED,
    ).apply {
        addDescriptor(outputReportRef)
    }

    val deviceInfoService = BluetoothGattService(
        BleUuids.SERVICE_DEVICE_INFO,
        BluetoothGattService.SERVICE_TYPE_PRIMARY,
    ).apply {
        addCharacteristic(pnpIdChar)
        addCharacteristic(manufacturerChar)
    }

    val batteryService = BluetoothGattService(
        BleUuids.SERVICE_BATTERY,
        BluetoothGattService.SERVICE_TYPE_PRIMARY,
    ).apply {
        addCharacteristic(batteryChar)
    }

    val hidService = BluetoothGattService(
        BleUuids.SERVICE_HID,
        BluetoothGattService.SERVICE_TYPE_PRIMARY,
    ).apply {
        addCharacteristic(hidInfoChar)
        addCharacteristic(reportMapChar)
        addCharacteristic(controlPointChar)
        addCharacteristic(protocolModeChar)
        addCharacteristic(inputReportChar)
        addCharacteristic(outputReportChar)
    }

    fun orderedServices(): List<BluetoothGattService> =
        listOf(deviceInfoService, batteryService, hidService)
}
