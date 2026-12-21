package app.padlink.core

import kotlin.math.max

/**
 * Pure timing and state-latching logic for ReportPump, with an injected monotonic clock.
 * - Newest state always wins (single slot, no queue).
 * - Changes are sent immediately, throttled by [minGapMs] (BLE 8, UDP 4).
 * - Unchanged state repeats every [activeRepeatMs] (16 ms) on the play screen,
 *   or [idleRepeatMs] (500 ms) elsewhere.
 * - Short button presses that happen and release between two sends are preserved via
 *   an OR-mask so the host receives the press first and the release on the next send.
 */
class ReportPumpLogic(
    var minGapMs: Long = BLE_MIN_GAP_MS,
    val activeRepeatMs: Long = ACTIVE_REPEAT_MS,
    val idleRepeatMs: Long = IDLE_REPEAT_MS,
    private val clockMs: () -> Long,
) {
    companion object {
        const val BLE_MIN_GAP_MS = 8L
        const val UDP_MIN_GAP_MS = 4L
        const val ACTIVE_REPEAT_MS = 16L
        const val IDLE_REPEAT_MS = 500L
    }

    var isPlayScreen: Boolean = true

    private val latest = PadState()
    private val lastSent = PadState()
    private val sendScratch = PadState()

    private var hasSubmitted = false
    private var hasSentOnce = false
    private var lastSendMs = 0L
    private var pressedSinceLastSend = 0

    fun submit(state: PadState) {
        latest.copyFrom(state)
        pressedSinceLastSend = pressedSinceLastSend or state.buttons
        hasSubmitted = true
    }

    fun reset() {
        latest.reset()
        lastSent.reset()
        sendScratch.reset()
        hasSubmitted = false
        hasSentOnce = false
        lastSendMs = 0L
        pressedSinceLastSend = 0
    }

    fun hasPendingChange(): Boolean {
        if (!hasSubmitted) return false
        if (!hasSentOnce) return true
        val missed = pressedSinceLastSend and latest.buttons.inv()
        return missed != 0 || !latest.contentEquals(lastSent)
    }

    fun nextWaitMs(nowMs: Long = clockMs()): Long {
        if (!hasSubmitted) return Long.MAX_VALUE
        if (!hasSentOnce) return 0L
        val elapsed = nowMs - lastSendMs
        if (hasPendingChange()) {
            return max(0L, minGapMs - elapsed)
        }
        val repeat = if (isPlayScreen) activeRepeatMs else idleRepeatMs
        return max(0L, repeat - elapsed)
    }

    /**
     * Populates [out] with the next state to transmit if due at [nowMs], without performing I/O.
     * Call [commitSend] once the transport accepts [out].
     */
    fun prepareSend(nowMs: Long = clockMs(), out: PadState): Boolean {
        if (!hasSubmitted) return false
        if (nextWaitMs(nowMs) > 0L) return false
        out.copyFrom(latest)
        val missed = pressedSinceLastSend and latest.buttons.inv()
        if (missed != 0) {
            out.buttons = latest.buttons or missed
        }
        return true
    }

    /** Records a successful send of [sentState] at [nowMs]. */
    fun commitSend(nowMs: Long, sentState: PadState) {
        lastSent.copyFrom(sentState)
        lastSendMs = nowMs
        hasSentOnce = true
        // Preserve any new button press that arrived while I/O was in flight.
        pressedSinceLastSend = (pressedSinceLastSend and sentState.buttons.inv()) or latest.buttons
    }

    /**
     * Attempts one send if due at [nowMs].
     * Returns true if [send] was invoked and accepted the state.
     */
    fun step(nowMs: Long = clockMs(), send: (PadState) -> Boolean): Boolean {
        if (!prepareSend(nowMs, sendScratch)) return false
        val accepted = send(sendScratch)
        if (!accepted) return false
        commitSend(nowMs, sendScratch)
        return true
    }
}
