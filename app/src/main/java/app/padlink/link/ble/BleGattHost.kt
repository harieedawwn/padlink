package app.padlink.link.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.BatteryManager
import app.padlink.link.ConnectionLog
import java.util.ArrayDeque

/**
 * Owns the BluetoothGattServer lifecycle, service queue (one at a time via onServiceAdded),
 * active schema reference, and battery percentage reads/notifications.
 */
internal class BleGattHost(
    private val appCtx: Context,
    private val btManager: BluetoothManager?,
    private val batteryManager: BatteryManager?,
    private val onServicesReady: () -> Unit,
    private val onServerFailure: () -> Unit,
) {
    @Volatile var schema = BleGattSchema()
        private set
    @Volatile var server: BluetoothGattServer? = null
        private set
    var servicesReady = false
        private set

    private val pendingServices = ArrayDeque<BluetoothGattService>()
    private var lastBatteryPct = -1

    @SuppressLint("MissingPermission")
    fun openAndBuild(adapter: BluetoothAdapter, callback: BluetoothGattServerCallback) {
        if (adapter.bluetoothLeAdvertiser == null) {
            onServerFailure()
            return
        }
        close()
        schema = BleGattSchema()
        val opened = try {
            btManager?.openGattServer(appCtx, callback)
        } catch (_: Throwable) {
            null
        }
        if (opened == null) {
            onServerFailure()
            return
        }
        server = opened
        pendingServices.clear()
        pendingServices.addAll(schema.orderedServices())
        addNextService()
    }

    @SuppressLint("MissingPermission")
    fun addNextService() {
        val srv = server ?: return
        val next = pendingServices.pollFirst()
        if (next == null) {
            servicesReady = true
            onServicesReady()
            return
        }
        val ok = try {
            srv.addService(next)
        } catch (_: Throwable) {
            false
        }
        if (!ok) onServerFailure()
    }

    @SuppressLint("MissingPermission")
    fun cancelConnection(device: BluetoothDevice) {
        if (BlePermissions.hasAll(appCtx)) {
            try {
                server?.cancelConnection(device)
            } catch (_: Throwable) {
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun close() {
        try {
            server?.close()
        } catch (_: Throwable) {
        }
        server = null
        servicesReady = false
        pendingServices.clear()
    }

    fun readBatteryPercent(): Byte =
        (batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 } ?: 100).toByte()

    fun notifyBatteryIfChanged(
        device: BluetoothDevice?,
        batteryNotifyEnabled: Boolean,
        linkEncrypted: Boolean,
        inFlight: Boolean,
    ) {
        val pct = readBatteryPercent().toInt()
        if (pct == lastBatteryPct) return
        lastBatteryPct = pct
        val dev = device ?: return
        val srv = server ?: return
        if (batteryNotifyEnabled && linkEncrypted && !inFlight) {
            BleSendPacer.notifyChar(srv, dev, schema.batteryChar, byteArrayOf(pct.toByte()))
        }
    }

    @SuppressLint("MissingPermission")
    fun setPreferredPhy2M(device: BluetoothDevice) {
        val srv = server ?: return
        if (!BlePermissions.hasAll(appCtx)) return
        try {
            srv.setPreferredPhy(
                device,
                BluetoothDevice.PHY_LE_2M_MASK,
                BluetoothDevice.PHY_LE_2M_MASK,
                BluetoothDevice.PHY_OPTION_NO_PREFERRED,
            )
            ConnectionLog.record("ble_phy_req_2m dev=${ConnectionLog.shortMac(device.address)}")
        } catch (t: Throwable) {
            ConnectionLog.record("ble_phy_req_2m_err err=${t.javaClass.simpleName}")
        }
    }

    @SuppressLint("MissingPermission")
    fun readPhy(device: BluetoothDevice) {
        val srv = server ?: return
        if (!BlePermissions.hasAll(appCtx)) return
        try {
            srv.readPhy(device)
        } catch (_: Throwable) {
        }
    }
}
