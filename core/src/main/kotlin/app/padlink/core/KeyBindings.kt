package app.padlink.core

/**
 * Volume key binding handler.
 * Volume keys are consumed only when bound; each press is held at least 40 ms.
 */
class KeyBindings(
    var volUp: Action? = null,
    var volDown: Action? = null,
) {
    companion object {
        const val MIN_HOLD_MS = 40L
    }

    private var upActive = false
    private var upReleasePending = false
    private var upMinReleaseMs = 0L

    private var downActive = false
    private var downReleasePending = false
    private var downMinReleaseMs = 0L

    fun setBindings(up: Action?, down: Action?) {
        if (volUp != up || volDown != down) {
            volUp = up
            volDown = down
            reset()
        }
    }

    fun onKeyDown(isVolUp: Boolean, nowMs: Long): Boolean {
        val action = if (isVolUp) volUp else volDown
        if (action == null) return false
        if (isVolUp) {
            if (!upActive) upMinReleaseMs = nowMs + MIN_HOLD_MS
            upActive = true
            upReleasePending = false
        } else {
            if (!downActive) downMinReleaseMs = nowMs + MIN_HOLD_MS
            downActive = true
            downReleasePending = false
        }
        return true
    }

    fun onKeyUp(isVolUp: Boolean, nowMs: Long): Boolean {
        val action = if (isVolUp) volUp else volDown
        if (action == null) return false
        if (isVolUp) {
            if (nowMs >= upMinReleaseMs) {
                upActive = false
                upReleasePending = false
            } else {
                upReleasePending = true
            }
        } else {
            if (nowMs >= downMinReleaseMs) {
                downActive = false
                downReleasePending = false
            } else {
                downReleasePending = true
            }
        }
        return true
    }

    /** Releases any key whose minimum hold time has elapsed. Returns true if state changed. */
    fun tick(nowMs: Long): Boolean {
        var changed = false
        if (upActive && upReleasePending && nowMs >= upMinReleaseMs) {
            upActive = false
            upReleasePending = false
            changed = true
        }
        if (downActive && downReleasePending && nowMs >= downMinReleaseMs) {
            downActive = false
            downReleasePending = false
            changed = true
        }
        return changed
    }

    fun nextDeadlineMs(): Long? {
        var next: Long? = null
        if (upActive && upReleasePending) next = upMinReleaseMs
        if (downActive && downReleasePending) {
            next = if (next == null) downMinReleaseMs else minOf(next, downMinReleaseMs)
        }
        return next
    }

    fun applyTo(state: PadState) {
        if (upActive) applyAction(volUp, state)
        if (downActive) applyAction(volDown, state)
    }

    fun reset() {
        upActive = false
        upReleasePending = false
        upMinReleaseMs = 0L
        downActive = false
        downReleasePending = false
        downMinReleaseMs = 0L
    }

    private fun applyAction(action: Action?, state: PadState) {
        when (action) {
            null -> Unit
            Action.LT -> state.lt = 1f
            Action.RT -> state.rt = 1f
            else -> state.buttons = state.buttons or action.btnBit
        }
    }
}
