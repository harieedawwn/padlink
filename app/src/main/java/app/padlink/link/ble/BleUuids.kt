package app.padlink.link.ble

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.util.UUID

enum class BleFailureKind {
    NONE,
    BLUETOOTH_OFF,
    NO_ADVERTISER,
}

object BleUuids {
    val SERVICE_DEVICE_INFO: UUID = uuid16(0x180A)
    val SERVICE_BATTERY: UUID = uuid16(0x180F)
    val SERVICE_HID: UUID = uuid16(0x1812)

    val CHAR_PNP_ID: UUID = uuid16(0x2A50)
    val CHAR_MANUFACTURER: UUID = uuid16(0x2A29)
    val CHAR_BATTERY_LEVEL: UUID = uuid16(0x2A19)
    val CHAR_HID_INFO: UUID = uuid16(0x2A4A)
    val CHAR_REPORT_MAP: UUID = uuid16(0x2A4B)
    val CHAR_HID_CONTROL_POINT: UUID = uuid16(0x2A4C)
    val CHAR_PROTOCOL_MODE: UUID = uuid16(0x2A4E)
    val CHAR_REPORT: UUID = uuid16(0x2A4D)

    val DESC_CCCD: UUID = uuid16(0x2902)
    val DESC_REPORT_REF: UUID = uuid16(0x2908)

    // Xbox Wireless Controller PnP ID: USB vendor Microsoft (0x045E), PID 0x0B13, ver 0x0509
    val PNP_ID_BYTES: ByteArray = byteArrayOf(0x02, 0x5E, 0x04, 0x13, 0x0B, 0x09, 0x05)
    val MANUFACTURER_BYTES: ByteArray = "PadLink".toByteArray(Charsets.UTF_8)
    val HID_INFO_BYTES: ByteArray = byteArrayOf(0x11, 0x01, 0x00, 0x03)
    val REPORT_REF_INPUT_1: ByteArray = byteArrayOf(0x01, 0x01)
    val REPORT_REF_OUTPUT_3: ByteArray = byteArrayOf(0x03, 0x02)

    fun loadReportMap(assets: AssetManager): ByteArray {
        val raw = assets.open("hid_descriptor.hex").bufferedReader().use { it.readText() }
        val tokens = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val out = ByteArray(tokens.size)
        for (i in tokens.indices) {
            out[i] = tokens[i].toInt(16).toByte()
        }
        return out
    }

    private fun uuid16(shortUuid: Int): UUID {
        val hex = shortUuid.toString(16).padStart(4, '0')
        return UUID.fromString("0000$hex-0000-1000-8000-00805F9B34FB")
    }
}

/** Persists 2902 CCCD values per bonded PC MAC address (lesson 2). */
class BleCccdStore(context: Context) {
    private val prefs = context.getSharedPreferences("padlink_ble_cccd", Context.MODE_PRIVATE)

    fun save(address: String, enabled: Boolean) {
        prefs.edit().putBoolean(address, enabled).apply()
    }

    /** Nothing saved for a bonded host counts as enabled. */
    fun isEnabledOrDefault(address: String): Boolean = prefs.getBoolean(address, true)

    /** True only when an enabled CCCD entry is explicitly persisted for [address]. */
    fun isSavedEnabled(address: String): Boolean = prefs.contains(address) && prefs.getBoolean(address, false)

    fun clear(address: String) {
        prefs.edit().remove(address).apply()
    }
}

object BlePermissions {
    fun required(): Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_ADVERTISE,
        )
    } else {
        emptyArray()
    }

    fun hasAll(context: Context): Boolean = required().all { perm ->
        ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }
}
