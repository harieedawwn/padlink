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
    fun dscpProbeTestsEfCs4ZeroWhenP95HighAndKeepsBest() {
        val probe = DscpProbe()
        assertEquals(DscpProbe.TC_EF, probe.currentTrafficClass)
        // Normal RTT <= 40 ms: stays on EF
        assertNull(probe.onSample(20, 30, 0L))
        assertNull(probe.onSample(20, 30, 6000L))
        assertEquals(DscpProbe.TC_EF, probe.currentTrafficClass)

        // High RTT > 40 ms for 5 s -> switches to CS4 (0x80)
        assertNull(probe.onSample(60, 60, 1000L))
        val swCs4 = probe.onSample(65, 65, 6000L)
        assertNotNull(swCs4)
        assertEquals(DscpProbe.TC_CS4, swCs4.trafficClass)
        assertFalse(swCs4.finished)

        // Better RTT on CS4 for 5 s -> switches to 0
        assertNull(probe.onSample(14, 14, 7000L))
        val swZero = probe.onSample(15, 15, 11000L)
        assertNotNull(swZero)
        assertEquals(DscpProbe.TC_ZERO, swZero.trafficClass)
        assertFalse(swZero.finished)
        assertEquals(15, swZero.cs4P95)

        // Worse RTT on 0 for 5 s -> picks CS4 (lowest p95) and finishes
        assertNull(probe.onSample(25, 25, 12000L))
        val done = probe.onSample(28, 28, 16000L)
        assertNotNull(done)
        assertTrue(done.finished)
        assertEquals(DscpProbe.TC_CS4, done.trafficClass)
        assertEquals(DscpProbe.TC_CS4, probe.currentTrafficClass)

        // Runs only once per session
        assertNull(probe.onSample(99, 99, 25000L))
        assertNull(probe.onSample(99, 99, 35000L))

        // Reset restores EF and allows probing again
        probe.reset()
        assertEquals(DscpProbe.TC_EF, probe.currentTrafficClass)
    }

    @Test
    fun sampleBufferComputesMedianP95P99AndWrappingDelta() {
        val buf = SampleBuffer(capacity = 128)
        for (i in 1..100) buf.record(i)
        val s = buf.summarize()
        assertEquals(100, s.count)
        assertEquals(51, s.medianMs)
        assertEquals(95, s.p95Ms)
        assertEquals(99, s.p99Ms)
        assertEquals(100, s.maxMs)

        assertEquals(5, wrappingU16Delta(65533, 2))
        val diag = diagnoseLargestDelay(
            isBle = false,
            touchAge = PercentileSummary(10, 2, 4, 5, 6),
            maxTouchPauseMs = 12,
            rtt = PercentileSummary(10, 8, 15, 42, 50),
            bleConfirm = PercentileSummary(),
            gapsOver30Ms = 4,
            gapsInScan = 3,
            phoneScans = 0,
        )
        assertEquals(DelayCause.PC_WIFI_SCAN, diag.cause)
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
