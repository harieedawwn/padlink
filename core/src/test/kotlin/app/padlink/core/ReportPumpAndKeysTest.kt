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
}
