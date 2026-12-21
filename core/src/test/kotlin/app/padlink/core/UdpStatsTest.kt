package app.padlink.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UdpStatsTest {
    @Test
    fun qrParserAcceptsQrAndManualIpv4() {
        assertEquals(
            ParsedHost("192.168.1.20", 47800),
            QrLinkParser.parse("padlink://192.168.1.20:47800"),
        )
        assertEquals(
            ParsedHost("192.168.42.129", 47800),
            QrLinkParser.parse("192.168.42.129"),
        )
        assertEquals(
            ParsedHost("10.0.0.5", 47805),
            QrLinkParser.parse("  10.0.0.5:47805  "),
        )
        assertNull(QrLinkParser.parse("192.168.1.20", allowBareIp = false))
        assertNull(QrLinkParser.parse("padlink://999.168.1.20:47800"))
        assertNull(QrLinkParser.parse("padlink://192.168.1.20:0"))
        assertNull(QrLinkParser.parse("padlink://192.168.1.20:70000"))
        assertNull(QrLinkParser.parse("http://192.168.1.20:47800"))
        assertNull(QrLinkParser.parse("192.168.01.20"))
        assertNull(QrLinkParser.parse(""))
    }

    @Test
    fun rttTrackerComputesMedianAndJitterOverWindow() {
        val tracker = RttTracker(windowSize = 20)
        assertNull(tracker.medianMs)
        assertNull(tracker.jitterMs)

        tracker.record(10)
        assertEquals(10, tracker.medianMs)
        assertEquals(0, tracker.jitterMs)

        tracker.record(20)
        assertEquals(15, tracker.medianMs)
        assertEquals(10, tracker.jitterMs)

        tracker.record(100)
        assertEquals(20, tracker.medianMs)
        assertEquals(45, tracker.jitterMs) // (|20-10| + |100-20|) / 2 = 45

        // Fill more than 20 samples of 8 ms to verify old outlier (100) drops out.
        repeat(20) { tracker.record(8) }
        assertEquals(8, tracker.medianMs)
        assertEquals(0, tracker.jitterMs)

        tracker.record(-5)
        assertEquals(8, tracker.medianMs)

        tracker.reset()
        assertNull(tracker.medianMs)
        assertNull(tracker.jitterMs)
    }
}
