package app.padlink.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
        assertNull(tracker.p95Ms)
        assertNull(tracker.jitterMs)
    }

    @Test
    fun rttTrackerComputesP95() {
        val tracker = RttTracker(windowSize = 20)
        for (v in 1L..20L) tracker.record(v)
        assertEquals(19, tracker.p95Ms)
    }

    @Test
    fun subnetMatchChecksIpv4Prefix() {
        val wifi = byteArrayOf(192.toByte(), 168.toByte(), 1, 55)
        val same = byteArrayOf(192.toByte(), 168.toByte(), 1, 20)
        val other = byteArrayOf(192.toByte(), 168.toByte(), 42, 10)
        assertTrue(isInIpv4Subnet(same, wifi, 24))
        assertFalse(isInIpv4Subnet(other, wifi, 24))
        assertTrue(isInIpv4Subnet(other, wifi, 16))
        assertFalse(isInIpv4Subnet(byteArrayOf(1, 2, 3), wifi, 24))
    }

    @Test
    fun dscpProbeSwitchesOnceWhenP95HighAndKeepsBetter() {
        val probe = DscpProbe()
        assertEquals(DscpProbe.TC_EF, probe.currentTrafficClass)
        // Normal RTT <= 40 ms: stays on EF
        assertNull(probe.onSample(20, 30, 0L))
        assertNull(probe.onSample(20, 30, 6000L))
        assertEquals(DscpProbe.TC_EF, probe.currentTrafficClass)

        // High RTT > 40 ms for 5 s -> switches to 0
        assertNull(probe.onSample(60, 60, 1000L))
        val sw = probe.onSample(65, 65, 6000L)
        assertNotNull(sw)
        assertEquals(DscpProbe.TC_ZERO, sw.trafficClass)
        assertFalse(sw.finished)

        // Better RTT on TC_ZERO for 5 s -> keeps TC_ZERO and finishes
        assertNull(probe.onSample(18, 18, 7000L))
        val done = probe.onSample(20, 20, 11000L)
        assertNotNull(done)
        assertTrue(done.finished)
        assertEquals(DscpProbe.TC_ZERO, done.trafficClass)
        assertEquals(DscpProbe.TC_ZERO, probe.currentTrafficClass)

        // Runs only once per session
        assertNull(probe.onSample(99, 99, 20000L))
        assertNull(probe.onSample(99, 99, 30000L))

        // Reset restores EF and allows probing again
        probe.reset()
        assertEquals(DscpProbe.TC_EF, probe.currentTrafficClass)
    }

    @Test
    fun eventLogRingCapsAt200AndShortMacRedacts() {
        val ring = EventLogRing(capacity = 200)
        for (i in 1..250) ring.add("e$i")
        val snap = ring.snapshot()
        assertEquals(200, snap.size)
        assertEquals("e51", snap.first())
        assertEquals("e250", snap.last())

        assertEquals("..CDEF", shortMac("11:22:33:44:cd:ef"))
        assertEquals("----", shortMac(null))
        assertEquals("----", shortMac(""))
    }
}
