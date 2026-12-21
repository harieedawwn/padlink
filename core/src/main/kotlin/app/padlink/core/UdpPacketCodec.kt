package app.padlink.core

import kotlin.math.roundToInt

sealed class UdpPacket {
    data class Beacon(val pcId: Int, val name: String) : UdpPacket()
    data class Hello(val clientId: Int, val name: String) : UdpPacket()
    data class Welcome(val session: Int, val slot: Int, val status: Int) : UdpPacket()
    data class State(
        val session: Int,
        val seq: Int,
        val timeMs: Int,
        val buttons: Int,
        val lt: Int,
        val rt: Int,
        val lx: Short,
        val ly: Short,
        val rx: Short,
        val ry: Short,
    ) : UdpPacket()

    data class Feedback(
        val session: Int,
        val echoTimeMs: Int,
        val strong: Int,
        val weak: Int,
        val lossPermille: Int = 0,
        val maxGapMs: Int = 0,
    ) : UdpPacket()

    data class Bye(val session: Int) : UdpPacket()

    data class Stats(
        val session: Int,
        val gapsOver30Ms: Int,
        val pcScans: Int,
        val gapsInScan: Int,
        val flags: Int = 0,
    ) : UdpPacket()
}

/**
 * Little-endian UDP packet codec for PadLink Wi-Fi and USB tethering.
 * Header: 0x50 0x4C ("PL"), version 0x01, type u8.
 */
object UdpPacketCodec {
    const val MAGIC_0: Byte = 0x50
    const val MAGIC_1: Byte = 0x4C
    const val VERSION: Byte = 0x01

    const val TYPE_BEACON: Int = 0x01
    const val TYPE_HELLO: Int = 0x02
    const val TYPE_WELCOME: Int = 0x03
    const val TYPE_STATE: Int = 0x10
    const val TYPE_FEEDBACK: Int = 0x11
    const val TYPE_BYE: Int = 0x12
    const val TYPE_STATS: Int = 0x13

    const val STATE_SIZE = 28
    const val WELCOME_SIZE = 10
    const val FEEDBACK_SIZE = 14
    const val FEEDBACK_EXT_SIZE = 18
    const val BYE_SIZE = 8
    const val STATS_SIZE = 16
    const val MAX_NAME_BYTES = 32

    /** Zero-allocation STATE packet encoder into [out]. Returns packet length (28). */
    fun encodeState(
        session: Int,
        seq: Int,
        timeMs: Int,
        state: PadState,
        out: ByteArray,
        offset: Int = 0,
    ): Int {
        require(out.size >= offset + STATE_SIZE) { "Buffer too small for STATE" }
        writeHeader(out, offset, TYPE_STATE)
        putI32Le(out, offset + 4, session)
        putI32Le(out, offset + 8, seq)
        putI32Le(out, offset + 12, timeMs)
        putU16Le(out, offset + 16, state.buttons and 0xFFFF)
        out[offset + 18] = (state.lt.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255).toByte()
        out[offset + 19] = (state.rt.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255).toByte()
        putI16Le(out, offset + 20, axisToI16(state.lx))
        putI16Le(out, offset + 22, axisToI16(state.ly))
        putI16Le(out, offset + 24, axisToI16(state.rx))
        putI16Le(out, offset + 26, axisToI16(state.ry))
        return STATE_SIZE
    }

    fun encodeHello(clientId: Int, name: String): ByteArray {
        val nameBytes = truncateUtf8(name, MAX_NAME_BYTES)
        val out = ByteArray(4 + 4 + 1 + nameBytes.size)
        writeHeader(out, 0, TYPE_HELLO)
        putI32Le(out, 4, clientId)
        out[8] = nameBytes.size.toByte()
        nameBytes.copyInto(out, destinationOffset = 9)
        return out
    }

    fun encodeBeacon(pcId: Int, name: String): ByteArray {
        val nameBytes = truncateUtf8(name, MAX_NAME_BYTES)
        val out = ByteArray(4 + 4 + 1 + nameBytes.size)
        writeHeader(out, 0, TYPE_BEACON)
        putI32Le(out, 4, pcId)
        out[8] = nameBytes.size.toByte()
        nameBytes.copyInto(out, destinationOffset = 9)
        return out
    }

    fun encodeWelcome(session: Int, slot: Int, status: Int): ByteArray {
        val out = ByteArray(WELCOME_SIZE)
        writeHeader(out, 0, TYPE_WELCOME)
        putI32Le(out, 4, session)
        out[8] = slot.toByte()
        out[9] = status.toByte()
        return out
    }

    fun encodeFeedback(
        session: Int,
        echoTimeMs: Int,
        strong: Int,
        weak: Int,
        lossPermille: Int = 0,
        maxGapMs: Int = 0,
    ): ByteArray {
        val out = ByteArray(FEEDBACK_EXT_SIZE)
        writeHeader(out, 0, TYPE_FEEDBACK)
        putI32Le(out, 4, session)
        putI32Le(out, 8, echoTimeMs)
        out[12] = strong.coerceIn(0, 255).toByte()
        out[13] = weak.coerceIn(0, 255).toByte()
        putU16Le(out, 14, lossPermille.coerceIn(0, 65535))
        putU16Le(out, 16, maxGapMs.coerceIn(0, 65535))
        return out
    }

    fun encodeFeedbackV1(session: Int, echoTimeMs: Int, strong: Int, weak: Int): ByteArray {
        val out = ByteArray(FEEDBACK_SIZE)
        writeHeader(out, 0, TYPE_FEEDBACK)
        putI32Le(out, 4, session)
        putI32Le(out, 8, echoTimeMs)
        out[12] = strong.coerceIn(0, 255).toByte()
        out[13] = weak.coerceIn(0, 255).toByte()
        return out
    }

    fun encodeBye(session: Int): ByteArray {
        val out = ByteArray(BYE_SIZE)
        writeHeader(out, 0, TYPE_BYE)
        putI32Le(out, 4, session)
        return out
    }

    fun encodeStats(
        session: Int,
        gapsOver30Ms: Int,
        pcScans: Int,
        gapsInScan: Int,
        flags: Int = 0,
    ): ByteArray {
        val out = ByteArray(STATS_SIZE)
        writeHeader(out, 0, TYPE_STATS)
        putI32Le(out, 4, session)
        putU16Le(out, 8, gapsOver30Ms.coerceIn(0, 65535))
        putU16Le(out, 10, pcScans.coerceIn(0, 65535))
        putU16Le(out, 12, gapsInScan.coerceIn(0, 65535))
        putU16Le(out, 14, flags.coerceIn(0, 65535))
        return out
    }

    fun decode(bytes: ByteArray, length: Int = bytes.size): UdpPacket? {
        if (length < 4 || length > bytes.size) return null
        if (bytes[0] != MAGIC_0 || bytes[1] != MAGIC_1 || bytes[2] != VERSION) return null
        return when (bytes[3].toInt() and 0xFF) {
            TYPE_BEACON -> decodeNamed(bytes, length) { id, name -> UdpPacket.Beacon(id, name) }
            TYPE_HELLO -> decodeNamed(bytes, length) { id, name -> UdpPacket.Hello(id, name) }
            TYPE_WELCOME -> {
                if (length != WELCOME_SIZE) return null
                UdpPacket.Welcome(
                    session = getI32Le(bytes, 4),
                    slot = bytes[8].toInt() and 0xFF,
                    status = bytes[9].toInt() and 0xFF,
                )
            }
            TYPE_STATE -> {
                if (length != STATE_SIZE) return null
                UdpPacket.State(
                    session = getI32Le(bytes, 4),
                    seq = getI32Le(bytes, 8),
                    timeMs = getI32Le(bytes, 12),
                    buttons = getU16Le(bytes, 16),
                    lt = bytes[18].toInt() and 0xFF,
                    rt = bytes[19].toInt() and 0xFF,
                    lx = getI16Le(bytes, 20),
                    ly = getI16Le(bytes, 22),
                    rx = getI16Le(bytes, 24),
                    ry = getI16Le(bytes, 26),
                )
            }
            TYPE_FEEDBACK -> {
                if (length != FEEDBACK_SIZE && length != FEEDBACK_EXT_SIZE) return null
                val loss = if (length == FEEDBACK_EXT_SIZE) getU16Le(bytes, 14) else 0
                val maxGap = if (length == FEEDBACK_EXT_SIZE) getU16Le(bytes, 16) else 0
                UdpPacket.Feedback(
                    session = getI32Le(bytes, 4),
                    echoTimeMs = getI32Le(bytes, 8),
                    strong = bytes[12].toInt() and 0xFF,
                    weak = bytes[13].toInt() and 0xFF,
                    lossPermille = loss,
                    maxGapMs = maxGap,
                )
            }
            TYPE_BYE -> {
                if (length != BYE_SIZE) return null
                UdpPacket.Bye(session = getI32Le(bytes, 4))
            }
            TYPE_STATS -> {
                if (length != STATS_SIZE) return null
                UdpPacket.Stats(
                    session = getI32Le(bytes, 4),
                    gapsOver30Ms = getU16Le(bytes, 8),
                    pcScans = getU16Le(bytes, 10),
                    gapsInScan = getU16Le(bytes, 12),
                    flags = getU16Le(bytes, 14),
                )
            }
            else -> null
        }
    }

    private fun <T> decodeNamed(bytes: ByteArray, length: Int, build: (Int, String) -> T): T? {
        if (length < 9) return null
        val nameLen = bytes[8].toInt() and 0xFF
        if (nameLen > MAX_NAME_BYTES || length != 9 + nameLen) return null
        val id = getI32Le(bytes, 4)
        val name = bytes.decodeToString(startIndex = 9, endIndex = 9 + nameLen)
        return build(id, name)
    }

    private fun axisToI16(v: Float): Short =
        (v.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32767, 32767).toShort()

    private fun truncateUtf8(s: String, maxBytes: Int): ByteArray {
        val full = s.encodeToByteArray()
        if (full.size <= maxBytes) return full
        var end = maxBytes
        while (end > 0 && (full[end].toInt() and 0xC0) == 0x80) end--
        return full.copyOf(end)
    }

    private fun writeHeader(out: ByteArray, offset: Int, type: Int) {
        out[offset] = MAGIC_0
        out[offset + 1] = MAGIC_1
        out[offset + 2] = VERSION
        out[offset + 3] = type.toByte()
    }

    private fun putU16Le(out: ByteArray, offset: Int, v: Int) {
        out[offset] = (v and 0xFF).toByte()
        out[offset + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private fun putI16Le(out: ByteArray, offset: Int, v: Short) {
        putU16Le(out, offset, v.toInt())
    }

    private fun putI32Le(out: ByteArray, offset: Int, v: Int) {
        out[offset] = (v and 0xFF).toByte()
        out[offset + 1] = ((v ushr 8) and 0xFF).toByte()
        out[offset + 2] = ((v ushr 16) and 0xFF).toByte()
        out[offset + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun getU16Le(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or ((b[offset + 1].toInt() and 0xFF) shl 8)

    private fun getI16Le(b: ByteArray, offset: Int): Short = getU16Le(b, offset).toShort()

    private fun getI32Le(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16) or
            ((b[offset + 3].toInt() and 0xFF) shl 24)
}
