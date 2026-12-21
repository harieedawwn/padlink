package app.padlink.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReportPumpAndKeysTest {
    @Test
    fun shortTapBetweenTwoSendsProducesPressThenRelease() {
        var now = 0L
        val pump = ReportPumpLogic(minGapMs = 8L, clockMs = { now })
        val sentButtons = mutableListOf<Int>()
        val send: (PadState) -> Boolean = { s ->
            sentButtons.add(s.buttons)
            true
        }

        // t=0: initial neutral send
        pump.submit(PadState())
        assertTrue(pump.step(now, send))
        assertEquals(listOf(0), sentButtons)

        // Short tap of A happens entirely inside the 8 ms gap
        now = 2L
        pump.submit(PadState(buttons = Btn.A))
        assertFalse(pump.step(now, send)) // throttled by minGapMs

        now = 4L
        pump.submit(PadState(buttons = 0))
        assertFalse(pump.step(now, send)) // still inside gap

        // t=8: gap elapsed -> must send PRESS first
        now = 8L
        assertTrue(pump.step(now, send))
        assertEquals(listOf(0, Btn.A), sentButtons)

        // t=12: release still throttled
        now = 12L
        assertEquals(4L, pump.nextWaitMs(now))
        assertFalse(pump.step(now, send))

        // t=16: next gap -> sends RELEASE
        now = 16L
        assertTrue(pump.step(now, send))
        assertEquals(listOf(0, Btn.A, 0), sentButtons)
    }

    @Test
    fun repeatIntervalSwitchesBetweenPlayScreenAndIdle() {
        var now = 0L
        val pump = ReportPumpLogic(minGapMs = 8L, clockMs = { now })
        var sends = 0
        val send: (PadState) -> Boolean = { sends++; true }

        pump.isPlayScreen = true
        pump.submit(PadState())
        assertTrue(pump.step(now, send))
        assertEquals(16L, pump.nextWaitMs(0L))

        now = 16L
        assertTrue(pump.step(now, send))
        assertEquals(2, sends)

        pump.isPlayScreen = false
        assertEquals(500L, pump.nextWaitMs(16L))
        now = 200L
        assertFalse(pump.step(now, send))
        now = 516L
        assertTrue(pump.step(now, send))
        assertEquals(3, sends)
    }

    @Test
    fun volumeKeyBindingsHoldAtLeast40Ms() {
        val keys = KeyBindings(volUp = Action.LB, volDown = null)
        val state = PadState()

        assertFalse(keys.onKeyDown(isVolUp = false, nowMs = 100L))
        assertTrue(keys.onKeyDown(isVolUp = true, nowMs = 100L))
        assertTrue(keys.onKeyUp(isVolUp = true, nowMs = 110L))

        // Still held at 130 ms (< 140 ms)
        assertFalse(keys.tick(130L))
        state.reset()
        keys.applyTo(state)
        assertTrue(state.isPressed(Btn.LB))

        // Released at 140 ms
        assertTrue(keys.tick(140L))
        state.reset()
        keys.applyTo(state)
        assertFalse(state.isPressed(Btn.LB))
    }

    @Test
    fun busyTransportRetryAndInFlightPressArePreserved() {
        var now = 0L
        val pump = ReportPumpLogic(minGapMs = 8L, clockMs = { now })
        val out = PadState()

        pump.submit(PadState())
        assertTrue(pump.prepareSend(now, out))
        pump.commitSend(now, out)

        // Short press+release of A while inside minGap; first attempt rejected (busy), second succeeds.
        now = 2L
        pump.submit(PadState(buttons = Btn.A))
        now = 4L
        pump.submit(PadState(buttons = 0))

        now = 8L
        assertTrue(pump.prepareSend(now, out))
        assertEquals(Btn.A, out.buttons)
        // Transport busy -> do NOT commitSend. Retry at 11 ms must still emit A.
        now = 11L
        assertTrue(pump.prepareSend(now, out))
        assertEquals(Btn.A, out.buttons)
        // Meanwhile button B is tapped while A is in flight outside lock.
        pump.submit(PadState(buttons = Btn.B))
        pump.submit(PadState(buttons = 0))
        pump.commitSend(now, out)

        // Next gap must emit B (preserved in-flight press), then neutral.
        now = 19L
        assertTrue(pump.prepareSend(now, out))
        assertEquals(Btn.B, out.buttons)
        pump.commitSend(now, out)

        now = 27L
        assertTrue(pump.prepareSend(now, out))
        assertEquals(0, out.buttons)
    }

    @Test
    fun udpStickMovementHasNoRepeatsAndCapsAt125Pps() {
        var now = 0L
        val pump = ReportPumpLogic(clockMs = { now }).apply { configureForUdp() }
        val sentTimes = mutableListOf<Long>()
        val send: (PadState) -> Boolean = { sentTimes.add(now); true }

        // Initial neutral send at t=0
        pump.submit(PadState())
        assertTrue(pump.step(now, send))

        // Simulate 1000 ms of 240 Hz stick movement (~every 4 ms)
        sentTimes.clear()
        for (t in 1L..1000L) {
            now = t
            if (t % 4L == 0L) {
                pump.submit(PadState(lx = ((t % 100L) / 100f)))
            }
            pump.step(now, send)
        }
        assertTrue(sentTimes.size <= 125, "Expected <= 125 pkt/s, got ${sentTimes.size}")

        // Verify no +4/+12 ms repeat after a single stick change (check inside activeRepeatMs=150 ms)
        now = 1012L
        pump.submit(PadState(lx = 0.77f))
        assertTrue(pump.step(now, send))
        val afterStick = sentTimes.size
        for (t in 1013L..1100L) {
            now = t
            pump.step(now, send)
        }
        assertEquals(afterStick, sentTimes.size, "Stick movement must not emit repeats")
    }

    @Test
    fun udpButtonChangeBypassesGapWithTwoRepeatsAndTriggerSlideHasNone() {
        var now = 0L
        val pump = ReportPumpLogic(clockMs = { now }).apply { configureForUdp() }
        val sentEvents = mutableListOf<Pair<Long, PadState>>()
        val send: (PadState) -> Boolean = { s ->
            sentEvents.add(now to PadState().apply { copyFrom(s) })
            true
        }

        pump.submit(PadState())
        assertTrue(pump.step(now, send))

        // Stick move at t=10
        now = 10L
        pump.submit(PadState(lx = 0.5f))
        assertTrue(pump.step(now, send))

        // Button A press at t=12 (only 2 ms after stick move) must bypass 8 ms gap
        now = 12L
        pump.submit(PadState(buttons = Btn.A, lx = 0.5f))
        assertTrue(pump.step(now, send))
        assertEquals(Btn.A, sentEvents.last().second.buttons)

        // Advance clock to t=60; should send exactly 2 repeats at +4 ms (16) and +12 ms (24)
        val countAtPress = sentEvents.size
        for (t in 13L..60L) {
            now = t
            pump.step(now, send)
        }
        assertEquals(countAtPress + 2, sentEvents.size)
        assertEquals(16L, sentEvents[countAtPress].first)
        assertEquals(24L, sentEvents[countAtPress + 1].first)

        // Trigger crossing 0 (0 -> 0.2) is discrete: immediate send + 2 repeats
        now = 61L
        pump.submit(PadState(buttons = Btn.A, lx = 0.5f, lt = 0.2f))
        assertTrue(pump.step(now, send))
        val countAtTrig0 = sentEvents.size
        for (t in 62L..100L) {
            now = t
            pump.step(now, send)
        }
        assertEquals(countAtTrig0 + 2, sentEvents.size)

        // Trigger sliding above 0 (0.2 -> 0.6) is NOT discrete: no repeats
        now = 110L
        pump.submit(PadState(buttons = Btn.A, lx = 0.5f, lt = 0.6f))
        assertTrue(pump.step(now, send))
        val countAtSlide = sentEvents.size
        for (t in 111L..200L) {
            now = t
            pump.step(now, send)
        }
        assertEquals(countAtSlide, sentEvents.size, "Trigger slide without crossing 0 must not repeat")
    }

    @Test
    fun udpHardCap200PpsHoldsUnderHeavySpam() {
        var now = 0L
        val pump = ReportPumpLogic(clockMs = { now }).apply { configureForUdp() }
        val sentTimes = mutableListOf<Long>()
        val send: (PadState) -> Boolean = { sentTimes.add(now); true }

        var toggle = false
        for (t in 0L..2500L) {
            now = t
            toggle = !toggle
            pump.submit(PadState(buttons = if (toggle) Btn.A else 0, lx = (t % 50) / 50f))
            pump.step(now, send)
        }

        // Check every 1000 ms sliding window <= 200 packets
        for (i in sentTimes.indices) {
            val start = sentTimes[i]
            var countInWindow = 0
            for (j in i until sentTimes.size) {
                if (sentTimes[j] - start < 1000L) countInWindow++ else break
            }
            assertTrue(
                countInWindow <= ReportPumpLogic.UDP_HARD_CAP_PPS,
                "Window starting at $start ms exceeded cap: $countInWindow",
            )
        }
    }
}
