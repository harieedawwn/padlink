package app.padlink.core

import kotlin.math.floor

data class RumbleCommand(
    val strong: Float,
    val weak: Float,
    val durationMs: Int,
)

/**
 * Encodes PadState into the 16-byte Xbox BLE HID Input Report 1 (little-endian, no report ID)
 * and decodes Output Report 3 (rumble). Zero allocation on the encode path.
 */
object HidReportEncoder {
    const val INPUT_REPORT_SIZE = 16
    const val OUTPUT_REPORT_ID: Byte = 0x03

    fun encode(state: PadState, out: ByteArray, offset: Int = 0) {
        require(out.size >= offset + INPUT_REPORT_SIZE) { "Output buffer too small" }

        putU16Le(out, offset + 0, axisToU16(state.lx))
        putU16Le(out, offset + 2, axisToU16(-state.ly))
        putU16Le(out, offset + 4, axisToU16(state.rx))
        putU16Le(out, offset + 6, axisToU16(-state.ry))
        putU16Le(out, offset + 8, triggerToU10(state.lt))
        putU16Le(out, offset + 10, triggerToU10(state.rt))
        out[offset + 12] = dpadToHat(state.buttons).toByte()
        putU16Le(out, offset + 13, mapButtons(state.buttons))
        out[offset + 15] = 0
    }

    fun decodeRumble(bytes: ByteArray): RumbleCommand? {
        val base = when {
            bytes.size == 8 -> 0
            bytes.size == 9 && bytes[0] == OUTPUT_REPORT_ID -> 1
            else -> return null
        }
        val mask = bytes[base].toInt() and 0xFF
        val strongRaw = (bytes[base + 3].toInt() and 0xFF).coerceIn(0, 100)
        val weakRaw = (bytes[base + 4].toInt() and 0xFF).coerceIn(0, 100)
        val durationMs = (bytes[base + 5].toInt() and 0xFF) * 10
        val strong = if ((mask and 0x02) != 0) strongRaw / 100f else 0f
        val weak = if ((mask and 0x01) != 0) weakRaw / 100f else 0f
        return RumbleCommand(strong = strong, weak = weak, durationMs = durationMs)
    }

    private fun axisToU16(v: Float): Int {
        val clamped = v.coerceIn(-1f, 1f).toDouble()
        return floor((clamped + 1.0) * 0.5 * 65535.0 + 0.5).toInt().coerceIn(0, 65535)
    }

    private fun triggerToU10(v: Float): Int {
        val clamped = v.coerceIn(0f, 1f).toDouble()
        return floor(clamped * 1023.0 + 0.5).toInt().coerceIn(0, 1023)
    }

    private fun dpadToHat(b: Int): Int {
        val up = (b and Btn.UP) != 0
        val down = (b and Btn.DOWN) != 0
        val left = (b and Btn.LEFT) != 0
        val right = (b and Btn.RIGHT) != 0
        return when {
            up && right && !down && !left -> 2
            down && right && !up && !left -> 4
            down && left && !up && !right -> 6
            up && left && !down && !right -> 8
            up && !down -> 1
            right && !left -> 3
            down && !up -> 5
            left && !right -> 7
            else -> 0
        }
    }

    private fun mapButtons(b: Int): Int {
        var r = 0
        if ((b and Btn.A) != 0) r = r or (1 shl 0)
        if ((b and Btn.B) != 0) r = r or (1 shl 1)
        if ((b and Btn.X) != 0) r = r or (1 shl 3)
        if ((b and Btn.Y) != 0) r = r or (1 shl 4)
        if ((b and Btn.LB) != 0) r = r or (1 shl 6)
        if ((b and Btn.RB) != 0) r = r or (1 shl 7)
        if ((b and Btn.VIEW) != 0) r = r or (1 shl 10)
        if ((b and Btn.MENU) != 0) r = r or (1 shl 11)
        if ((b and Btn.GUIDE) != 0) r = r or (1 shl 12)
        if ((b and Btn.L3) != 0) r = r or (1 shl 13)
        if ((b and Btn.R3) != 0) r = r or (1 shl 14)
        return r
    }

    private fun putU16Le(out: ByteArray, offset: Int, value: Int) {
        out[offset] = (value and 0xFF).toByte()
        out[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }
}
