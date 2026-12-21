package app.padlink.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LowLatencyTimingTest {
    @Test
    fun bleButtonEdgeSkipsGapAndUnchangedRepeatsAt100Ms() {
        var now = 0L
        val pump = ReportPumpLogic(clockMs = { now }).apply { configureForBle(fastDispatch = true) }
        val sent = mutableListOf<Pair<Long, PadState>>()
        val send: (PadState) -> Boolean = { s ->
            sent.add(now to PadState().apply { copyFrom(s) })
            true
        }

        pump.submit(PadState())
        assertTrue(pump.step(now, send))

        // Stick move at t=10
        now = 10L
        pump.submit(PadState(lx = 0.5f))
        assertTrue(pump.step(now, send))

        // Button press at t=12 (2 ms after stick) bypasses 8 ms gap
        now = 12L
        pump.submit(PadState(buttons = Btn.A, lx = 0.5f))
        assertEquals(0L, pump.nextWaitMs(now))
        assertTrue(pump.step(now, send))
        assertEquals(Btn.A, sent.last().second.buttons)

        // Trigger crossing 0 at t=14 also bypasses gap
        now = 14L
        pump.submit(PadState(buttons = Btn.A, lx = 0.5f, lt = 0.25f))
        assertEquals(0L, pump.nextWaitMs(now))
        assertTrue(pump.step(now, send))

        // Unchanged BLE state repeats at 100 ms on play screen (not 16 ms)
        assertEquals(100L, pump.nextWaitMs(14L))
        now = 113L
        assertFalse(pump.step(now, send))
        now = 114L
        assertTrue(pump.step(now, send))

        // Turning switch B1+B2 off restores legacy 8 ms gap and 16 ms repeat
        pump.configureForBle(fastDispatch = false)
        assertEquals(16L, pump.nextWaitMs(114L))
        now = 116L
        pump.submit(PadState(buttons = 0, lx = 0.5f, lt = 0.25f))
        assertEquals(6L, pump.nextWaitMs(now))
        assertFalse(pump.step(now, send))
    }

    @Test
    fun udpKeepAliveIs20MsWhileHotThen150MsAfter3sAndCapHolds() {
        var now = 0L
        val pump = ReportPumpLogic(clockMs = { now }).apply { configureForUdp(fastKeepAlive = true) }
        val sentTimes = mutableListOf<Long>()
        val send: (PadState) -> Boolean = { sentTimes.add(now); true }

        // No touch yet -> 150 ms keep-alive
        pump.submit(PadState())
        assertTrue(pump.step(now, send))
        assertEquals(150L, pump.nextWaitMs(now))

        // Finger down at t=100 -> 20 ms keep-alive for as long as finger stays down
        now = 100L
        pump.onTouchActivity(isDown = true, nowMs = now)
        assertEquals(0L, pump.nextWaitMs(now))
        assertTrue(pump.step(now, send))
        assertEquals(20L, pump.nextWaitMs(100L))
        now = 120L
        assertTrue(pump.step(now, send))
        // Even 5 s later while finger still down -> still 20 ms
        now = 5120L
        assertTrue(pump.step(now, send))
        assertEquals(20L, pump.nextWaitMs(5120L))

        // Finger lifts at t=5200 -> 20 ms for 3 s, then 150 ms at t=8200
        now = 5200L
        pump.onTouchActivity(isDown = false, nowMs = now)
        assertTrue(pump.step(now, send))
        assertEquals(20L, pump.nextWaitMs(5200L))
        now = 8180L
        assertTrue(pump.step(now, send))
        assertEquals(20L, pump.nextWaitMs(8180L))
        now = 8200L
        assertEquals(130L, pump.nextWaitMs(8200L))
        assertFalse(pump.step(now, send))
        now = 8330L
        assertTrue(pump.step(now, send))

        // Switch C1 off -> 150 ms even while finger is down
        pump.configureForUdp(fastKeepAlive = false)
        pump.onTouchActivity(isDown = true, nowMs = 8330L)
        assertEquals(150L, pump.nextWaitMs(8330L))
    }

    @Test
    fun udpHardCap200PpsStillWinsWithFastKeepAlive() {
        var now = 0L
        val pump = ReportPumpLogic(clockMs = { now }).apply { configureForUdp(fastKeepAlive = true) }
        val sentTimes = mutableListOf<Long>()
        val send: (PadState) -> Boolean = { sentTimes.add(now); true }

        pump.onTouchActivity(isDown = true, nowMs = 0L)
        var toggle = false
        for (t in 0L..2000L) {
            now = t
            toggle = !toggle
            pump.submit(PadState(buttons = if (toggle) Btn.A else 0, lx = (t % 40) / 40f))
            pump.step(now, send)
        }
        for (i in sentTimes.indices) {
            val start = sentTimes[i]
            var count = 0
            for (j in i until sentTimes.size) {
                if (sentTimes[j] - start < 1000L) count++ else break
            }
            assertTrue(count <= ReportPumpLogic.UDP_HARD_CAP_PPS, "Exceeded 200 pkt/s cap: $count")
        }
    }
}
