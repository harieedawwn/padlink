package app.padlink.link.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import app.padlink.link.ConnectionLog

/**
 * Handles BLE LE HID advertising (with scan-response name fallback),
 * the GATT client connection-priority booster (lesson 4),
 * and Bluetooth/bond/battery system broadcasts (lesson 6).
 */
internal class BleRadioHelper(
    private val appCtx: Context,
    private val handler: Handler,
    private val onAdvertisingStarted: () -> Unit,
    private val onNoAdvertiser: () -> Unit,
    private val onBluetoothOff: () -> Unit,
    private val onBluetoothOn: () -> Unit,
    private val onBondStateChanged: (BluetoothDevice, Int) -> Unit,
    private val onBatteryChanged: () -> Unit,
    private val onLocalNameChanged: (String?) -> Unit,
) {
    private var advertiser: BluetoothLeAdvertiser? = null
    private var priorityGatt: BluetoothGatt? = null
    private var advertising = false
    private var retriedWithoutName = false
    private var receiversRegistered = false

    @SuppressLint("MissingPermission")
    fun startAdvertising(adapter: BluetoothAdapter, includeName: Boolean): Boolean {
        val adv = adapter.bluetoothLeAdvertiser ?: return false
        stopAdvertising()
        advertiser = adv
        retriedWithoutName = !includeName
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true)
            .setTimeout(0)
            .build()
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(ParcelUuid(BleUuids.SERVICE_HID))
            .build()
        val scanResponse = if (includeName) {
            AdvertiseData.Builder().setIncludeDeviceName(true).build()
        } else {
            null
        }
        return try {
            adv.startAdvertising(settings, data, scanResponse, advertiseCallback)
            advertising = true
            ConnectionLog.record("ble_adv_start includeName=$includeName")
            true
        } catch (_: Throwable) {
            advertising = false
            ConnectionLog.record("ble_adv_start_exception includeName=$includeName")
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopAdvertising() {
        if (!advertising) return
        advertising = false
        ConnectionLog.record("ble_adv_stop")
        try {
            if (BlePermissions.hasAll(appCtx)) {
                advertiser?.stopAdvertising(advertiseCallback)
            }
        } catch (_: Throwable) {
        }
    }

    @SuppressLint("MissingPermission")
    fun hasBondedComputer(adapter: BluetoothAdapter): Boolean {
        if (!BlePermissions.hasAll(appCtx)) return false
        return try {
            adapter.bondedDevices?.any { dev ->
                dev.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.COMPUTER
            } == true
        } catch (_: Throwable) {
            false
        }
    }

    fun hasBondedComputerIfEnabled(): Boolean {
        val mgr = appCtx.getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager
        val adapter = mgr?.adapter?.takeIf { it.isEnabled } ?: return false
        return hasBondedComputer(adapter)
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    fun requestHighPriorityClient(device: BluetoothDevice) {
        // lesson 4: open a GATT client after notifications are on and request HIGH priority; never during pairing.
        if (!BlePermissions.hasAll(appCtx)) return
        closePriorityClient()
        try {
            priorityGatt = device.connectGatt(appCtx, false, priorityClientCallback, BluetoothDevice.TRANSPORT_LE)
        } catch (_: Throwable) {
            priorityGatt = null
        }
    }

    @SuppressLint("MissingPermission")
    fun closePriorityClient() {
        try {
            priorityGatt?.close()
        } catch (_: Throwable) {
        }
        priorityGatt = null
    }

    fun registerReceivers() {
        if (receiversRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_LOCAL_NAME_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        ContextCompat.registerReceiver(appCtx, systemReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        receiversRegistered = true
    }

    fun unregisterReceivers() {
        if (!receiversRegistered) return
        receiversRegistered = false
        try {
            appCtx.unregisterReceiver(systemReceiver)
        } catch (_: Throwable) {
        }
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            handler.post {
                ConnectionLog.record("ble_adv_ok")
                onAdvertisingStarted()
            }
        }

        override fun onStartFailure(errorCode: Int) {
            handler.post {
                advertising = false
                ConnectionLog.record("ble_adv_fail code=$errorCode")
                if (errorCode == ADVERTISE_FAILED_DATA_TOO_LARGE && !retriedWithoutName) {
                    val mgr = appCtx.getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager
                    val adapter = mgr?.adapter
                    if (adapter != null && adapter.isEnabled && startAdvertising(adapter, includeName = false)) {
                        return@post
                    }
                }
                onNoAdvertiser()
            }
        }
    }

    private val priorityClientCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                try {
                    gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                } catch (_: Throwable) {
                }
            }
        }
    }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    // lesson 6: turning Bluetooth off and on rebuilds GATT server and advertising on STATE_ON.
                    if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                        handler.post {
                            ConnectionLog.record("ble_bt_state state=$state")
                            onBluetoothOff()
                        }
                    } else if (state == BluetoothAdapter.STATE_ON) {
                        handler.post {
                            ConnectionLog.record("ble_bt_state state=ON")
                            onBluetoothOn()
                        }
                    }
                }
                BluetoothAdapter.ACTION_LOCAL_NAME_CHANGED -> {
                    val name = intent.getStringExtra(BluetoothAdapter.EXTRA_LOCAL_NAME)
                    handler.post { onLocalNameChanged(name) }
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val dev = getParcelableDevice(intent) ?: return
                    val bond = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
                    handler.post { onBondStateChanged(dev, bond) }
                }
                Intent.ACTION_BATTERY_CHANGED -> handler.post { onBatteryChanged() }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun getParcelableDevice(intent: Intent): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
}
