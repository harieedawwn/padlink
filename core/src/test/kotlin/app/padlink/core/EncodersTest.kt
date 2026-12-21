package app.padlink.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class EncodersTest {
    private fun hex(s: String): ByteArray =
        s.trim().split(Regex("\\s+")).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun bleHidNeutralGoldenVector() {
        val out = ByteArray(HidReportEncoder.INPUT_REPORT_SIZE)
        HidReportEncoder.encode(PadState(), out)
        assertContentEquals(
            hex("00 80 00 80 00 80 00 80 00 00 00 00 00 00 00 00"),
            out,
        )
    }

    @Test
    fun bleHidPressedGoldenVector() {
        val state = PadState(
            buttons = Btn.A or Btn.UP or Btn.RIGHT,
            lt = 1f,
            lx = 1f,
        )
        val out = ByteArray(HidReportEncoder.INPUT_REPORT_SIZE)
        HidReportEncoder.encode(state, out)
        assertContentEquals(
            hex("FF FF 00 80 00 80 00 80 FF 03 00 00 02 01 00 00"),
            out,
        )
    }

    @Test
    fun bleHidRumbleDecodes8And9Bytes() {
        val r8 = byteArrayOf(0x03, 0, 0, 80, 40, 15, 0, 0)
        val cmd8 = HidReportEncoder.decodeRumble(r8)
        assertNotNull(cmd8)
        assertEquals(0.8f, cmd8.strong, 0.001f)
        assertEquals(0.4f, cmd8.weak, 0.001f)
        assertEquals(150, cmd8.durationMs)

        val r9 = byteArrayOf(0x03, 0x02, 0, 0, 100, 50, 20, 0, 0)
        val cmd9 = HidReportEncoder.decodeRumble(r9)
        assertNotNull(cmd9)
        assertEquals(1.0f, cmd9.strong, 0.001f)
        assertEquals(0.0f, cmd9.weak, 0.001f)
        assertEquals(200, cmd9.durationMs)

        assertNull(HidReportEncoder.decodeRumble(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun udpStateGoldenVector() {
        val state = PadState(
            buttons = Btn.A or Btn.UP,
            lt = 1f,
            lx = 1f,
            ry = -1f,
        )
        val buf = ByteArray(UdpPacketCodec.STATE_SIZE)
        val len = UdpPacketCodec.encodeState(
            session = 0x11223344,
            seq = 1,
            timeMs = 1000,
            state = state,
            out = buf,
        )
        assertEquals(UdpPacketCodec.STATE_SIZE, len)
        val sharedHex = checkNotNull(
            EncodersTest::class.java.getResource("/udp_golden_state.hex"),
        ).readText()
        assertContentEquals(hex(sharedHex), buf)
        val decoded = UdpPacketCodec.decode(buf) as UdpPacket.State
        assertEquals(0x11223344, decoded.session)
        assertEquals(1, decoded.seq)
        assertEquals(1000, decoded.timeMs)
        assertEquals(Btn.A or Btn.UP, decoded.buttons)
        assertEquals(255, decoded.lt)
        assertEquals(0, decoded.rt)
        assertEquals(32767.toShort(), decoded.lx)
        assertEquals((-32767).toShort(), decoded.ry)
    }

    @Test
    fun udpControlPacketsRoundTrip() {
        val beacon = UdpPacketCodec.decode(UdpPacketCodec.encodeBeacon(42, "My-PC"))
        assertEquals(UdpPacket.Beacon(42, "My-PC"), beacon)

        val hello = UdpPacketCodec.decode(UdpPacketCodec.encodeHello(99, "Điện thoại"))
        assertEquals(UdpPacket.Hello(99, "Điện thoại"), hello)

        val welcome = UdpPacketCodec.decode(UdpPacketCodec.encodeWelcome(7, 2, 0))
        assertEquals(UdpPacket.Welcome(7, 2, 0), welcome)

        val feedback = UdpPacketCodec.decode(UdpPacketCodec.encodeFeedback(7, 1234, 200, 100, 35, 22))
        assertEquals(UdpPacket.Feedback(7, 1234, 200, 100, 35, 22), feedback)

        val feedbackV1Bytes = UdpPacketCodec.encodeFeedbackV1(7, 1234, 200, 100)
        assertEquals(UdpPacketCodec.FEEDBACK_SIZE, feedbackV1Bytes.size)
        val feedbackV1 = UdpPacketCodec.decode(feedbackV1Bytes)
        assertEquals(UdpPacket.Feedback(7, 1234, 200, 100, 0, 0), feedbackV1)

        val feedbackExtBytes = UdpPacketCodec.encodeFeedback(7, 1234, 200, 100, 1000, 65000)
        assertEquals(UdpPacketCodec.FEEDBACK_EXT_SIZE, feedbackExtBytes.size)
        assertEquals(UdpPacket.Feedback(7, 1234, 200, 100, 1000, 65000), UdpPacketCodec.decode(feedbackExtBytes))

        val bye = UdpPacketCodec.decode(UdpPacketCodec.encodeBye(7))
        assertEquals(UdpPacket.Bye(7), bye)

        assertNull(UdpPacketCodec.decode(byteArrayOf(0x00, 0x00, 0x01, 0x12, 0, 0, 0, 0)))
        // Older/unknown packet types are safely ignored
        assertNull(UdpPacketCodec.decode(byteArrayOf(0x50, 0x4C, 0x01, 0x7F, 1, 2, 3, 4)))
    }

    @Test
    fun udpStatsGoldenVectorAndWrongLengths() {
        val sharedHex = checkNotNull(
            EncodersTest::class.java.getResource("/udp_golden_stats.hex"),
        ).readText()
        val golden = hex(sharedHex)
        assertEquals(UdpPacketCodec.STATS_SIZE, golden.size)

        val encoded = UdpPacketCodec.encodeStats(
            session = 0x11223344,
            gapsOver30Ms = 12,
            pcScans = 3,
            gapsInScan = 2,
            flags = 0x0007,
        )
        assertContentEquals(golden, encoded)

        val decoded = UdpPacketCodec.decode(golden)
        assertEquals(
            UdpPacket.Stats(
                session = 0x11223344,
                gapsOver30Ms = 12,
                pcScans = 3,
                gapsInScan = 2,
                flags = 0x0007,
            ),
            decoded,
        )

        // Wrong lengths rejected
        assertNull(UdpPacketCodec.decode(golden.copyOf(15)))
        assertNull(UdpPacketCodec.decode(golden + byteArrayOf(0)))
    }
}
