package app.padlink.core

import kotlin.math.max
import kotlin.math.min

/**
 * Pure timing and state-latching logic for ReportPump, with an injected monotonic clock.
 * - Newest state always wins (single slot, no queue).
 * - BLE: changes throttled by [BLE_MIN_GAP_MS] (8 ms), repeat 16 ms play / 500 ms idle.
 * - UDP: analog stick/slide throttled by [UDP_ANALOG_GAP_MS] (8 ms, <= 125 pkt/s) with no repeats;
 *   discrete changes (buttons, D-pad, trigger crossing 0) bypass the 8 ms gap and retransmit at
 *   +4 ms and +12 ms; hard cap [UDP_HARD_CAP_PPS] (200 pkt/s).
 * - Short button presses between two sends are preserved via an OR-mask so the host receives
 *   the press first and the release on the next send.
 */
class ReportPumpLogic(
    var minGapMs: Long = BLE_MIN_GAP_MS,
    var activeRepeatMs: Long = ACTIVE_REPEAT_MS,
    var idleRepeatMs: Long = IDLE_REPEAT_MS,
    private val clockMs: () -> Long,
) {
    companion object {
        const val BLE_MIN_GAP_MS = 8L
        const val UDP_MIN_GAP_MS = 8L
        const val UDP_ANALOG_GAP_MS = 8L
        const val ACTIVE_REPEAT_MS = 16L
        const val BLE_ACTIVE_REPEAT_MS = 100L
        const val BLE_LEGACY_ACTIVE_REPEAT_MS = 16L
        const val IDLE_REPEAT_MS = 500L
        const val UDP_ACTIVE_REPEAT_MS = 150L
        const val UDP_FAST_KEEPALIVE_MS = 20L
        const val UDP_TOUCH_HOT_WINDOW_MS = 3_000L
        const val UDP_IDLE_REPEAT_MS = 250L
        const val UDP_RETRANSMIT_1_MS = 4L
        const val UDP_RETRANSMIT_2_MS = 12L
        const val UDP_HARD_CAP_PPS = 200
        private const val RATE_RING_CAP = 256
    }

    var isPlayScreen: Boolean = true
    var bypassGapOnDiscrete: Boolean = false
    var discreteRetransmitsEnabled: Boolean = false
    var fastKeepAliveEnabled: Boolean = false
    var maxPacketsPerSec: Int = 0

    private val latest = PadState()
    private val lastSent = PadState()
    private val sendScratch = PadState()

    private var hasSubmitted = false
    private var hasSentOnce = false
    private var lastSendMs = 0L
    private var pressedSinceLastSend = 0
    private var retransmit1DueMs = 0L
    private var retransmit2DueMs = 0L
    private var fingerDown = false
    private var hasTouchActivity = false
    private var lastTouchMs = 0L

    private val rateTimes = LongArray(RATE_RING_CAP)
    private var rateHead = 0
    private var rateCount = 0

    fun configureForBle(fastDispatch: Boolean = true) {
        minGapMs = BLE_MIN_GAP_MS
        activeRepeatMs = if (fastDispatch) BLE_ACTIVE_REPEAT_MS else BLE_LEGACY_ACTIVE_REPEAT_MS
        idleRepeatMs = IDLE_REPEAT_MS
        bypassGapOnDiscrete = fastDispatch
        discreteRetransmitsEnabled = false
        fastKeepAliveEnabled = false
        maxPacketsPerSec = 0
    }

    fun configureForUdp(fastKeepAlive: Boolean = true) {
        minGapMs = UDP_ANALOG_GAP_MS
        activeRepeatMs = UDP_ACTIVE_REPEAT_MS
        idleRepeatMs = UDP_IDLE_REPEAT_MS
        bypassGapOnDiscrete = true
        discreteRetransmitsEnabled = true
        fastKeepAliveEnabled = fastKeepAlive
        maxPacketsPerSec = UDP_HARD_CAP_PPS
    }

    fun onTouchActivity(isDown: Boolean, nowMs: Long = clockMs()) {
        fingerDown = isDown
        hasTouchActivity = true
        lastTouchMs = nowMs
    }

    fun isTouchHot(nowMs: Long = clockMs()): Boolean =
        fingerDown || (hasTouchActivity && (nowMs - lastTouchMs) in 0L until UDP_TOUCH_HOT_WINDOW_MS)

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
        retransmit1DueMs = 0L
        retransmit2DueMs = 0L
        fingerDown = false
        hasTouchActivity = false
        lastTouchMs = 0L
        rateHead = 0
        rateCount = 0
    }

    fun isDiscreteChange(prev: PadState, next: PadState): Boolean =
        prev.buttons != next.buttons ||
            (prev.lt > 0f) != (next.lt > 0f) ||
            (prev.rt > 0f) != (next.rt > 0f)

    fun hasPendingChange(): Boolean {
        if (!hasSubmitted) return false
        if (!hasSentOnce) return true
        val missed = pressedSinceLastSend and latest.buttons.inv()
        return missed != 0 || !latest.contentEquals(lastSent)
    }

    fun hasPendingDiscreteChange(): Boolean {
        if (!hasSubmitted || !hasSentOnce) return false
        val missed = pressedSinceLastSend and latest.buttons.inv()
        return missed != 0 || isDiscreteChange(lastSent, latest)
    }

    fun packetsPerSec(nowMs: Long = clockMs()): Int {
        evictOldRates(nowMs)
        return rateCount
    }

    fun nextWaitMs(nowMs: Long = clockMs()): Long {
        if (!hasSubmitted) return Long.MAX_VALUE
        val capWait = capWaitMs(nowMs)
        if (!hasSentOnce) return capWait
        val elapsed = nowMs - lastSendMs
        if (hasPendingDiscreteChange()) {
            val w = if (bypassGapOnDiscrete) 0L else max(0L, minGapMs - elapsed)
            return max(w, capWait)
        }
        val baseWait = if (hasPendingChange()) {
            max(0L, minGapMs - elapsed)
        } else {
            val repeat = if (isPlayScreen) {
                if (fastKeepAliveEnabled && isTouchHot(nowMs)) UDP_FAST_KEEPALIVE_MS else activeRepeatMs
            } else {
                idleRepeatMs
            }
            max(0L, repeat - elapsed)
        }
        var retxWait = Long.MAX_VALUE
        if (retransmit1DueMs > 0L) {
            retxWait = min(retxWait, max(0L, retransmit1DueMs - nowMs))
        }
        if (retransmit2DueMs > 0L) {
            retxWait = min(retxWait, max(0L, retransmit2DueMs - nowMs))
        }
        return max(min(baseWait, retxWait), capWait)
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
        val wasDiscrete = hasSentOnce && isDiscreteChange(lastSent, sentState)
        lastSent.copyFrom(sentState)
        lastSendMs = nowMs
        hasSentOnce = true
        // Preserve any new button press that arrived while I/O was in flight.
        pressedSinceLastSend = (pressedSinceLastSend and sentState.buttons.inv()) or latest.buttons
        recordRate(nowMs)
        if (discreteRetransmitsEnabled) {
            if (wasDiscrete) {
                retransmit1DueMs = nowMs + UDP_RETRANSMIT_1_MS
                retransmit2DueMs = nowMs + UDP_RETRANSMIT_2_MS
            } else {
                if (retransmit1DueMs in 1L..nowMs) retransmit1DueMs = 0L
                if (retransmit2DueMs in 1L..nowMs) retransmit2DueMs = 0L
            }
        } else {
            retransmit1DueMs = 0L
            retransmit2DueMs = 0L
        }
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

    private fun evictOldRates(nowMs: Long) {
        while (rateCount > 0 && nowMs - rateTimes[rateHead] >= 1000L) {
            rateHead = (rateHead + 1) % RATE_RING_CAP
            rateCount--
        }
    }

    private fun capWaitMs(nowMs: Long): Long {
        evictOldRates(nowMs)
        if (maxPacketsPerSec <= 0 || rateCount < maxPacketsPerSec) return 0L
        return max(0L, rateTimes[rateHead] + 1000L - nowMs)
    }

    private fun recordRate(nowMs: Long) {
        evictOldRates(nowMs)
        if (rateCount == RATE_RING_CAP) {
            rateHead = (rateHead + 1) % RATE_RING_CAP
            rateCount--
        }
        val idx = (rateHead + rateCount) % RATE_RING_CAP
        rateTimes[idx] = nowMs
        rateCount++
    }
}
