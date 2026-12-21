package app.padlink.ui.play

import android.graphics.Rect
import app.padlink.core.Btn
import app.padlink.core.Control
import app.padlink.core.ControlKind
import app.padlink.core.ControlMode
import app.padlink.core.LayoutCodec
import app.padlink.core.TouchEngine
import app.padlink.ui.common.PadRenderer
import app.padlink.ui.theme.PadStrokeTokens
import kotlin.math.abs
import kotlin.math.min

/**
 * Zero-allocation visual state tracker for [PadView]: computes press animations
 * (40 ms press-in, 90 ms ease-out return), turbo ticks, haptic triggers, and
 * union dirty bounds so only changed regions invalidate.
 */
internal class PadVisualTracker {
    companion object {
        private const val MAX_CONTROLS = LayoutCodec.MAX_CONTROLS_PER_ORIENTATION
        private const val DPAD_BITS_MASK = Btn.UP or Btn.DOWN or Btn.LEFT or Btn.RIGHT
    }

    private val prevActive = BooleanArray(MAX_CONTROLS)
    private val pressRaw = FloatArray(MAX_CONTROLS)
    private val lastBx = FloatArray(MAX_CONTROLS)
    private val lastBy = FloatArray(MAX_CONTROLS)
    private val lastOx = FloatArray(MAX_CONTROLS)
    private val lastOy = FloatArray(MAX_CONTROLS)
    private val lastTrig = FloatArray(MAX_CONTROLS)
    private val lastDpad = IntArray(MAX_CONTROLS)
    private val isTurboControl = BooleanArray(MAX_CONTROLS)
    private val isToggleControl = BooleanArray(MAX_CONTROLS)

    val dirtyRect = Rect()
    private val scratchRect = Rect()

    var anyDirty: Boolean = false
        private set
    var needNextFrame: Boolean = false
        private set
    var shouldTriggerHaptic: Boolean = false
        private set

    fun resetForControls(controls: List<Control>, engine: TouchEngine, count: Int) {
        for (i in 0 until count) {
            val c = controls[i]
            prevActive[i] = false
            pressRaw[i] = 0f
            lastBx[i] = engine.getStickBaseX(i)
            lastBy[i] = engine.getStickBaseY(i)
            lastOx[i] = 0f; lastOy[i] = 0f; lastTrig[i] = 0f; lastDpad[i] = 0
            isTurboControl[i] = c.kind == ControlKind.BUTTON && c.effectiveMode() == ControlMode.TURBO
            isToggleControl[i] = c.kind == ControlKind.BUTTON && c.effectiveMode() == ControlMode.TOGGLE
        }
    }

    fun hasAnyTurboPressed(count: Int): Boolean {
        var i = 0
        while (i < count) {
            if (isTurboControl[i] && prevActive[i]) return true
            i++
        }
        return false
    }

    fun sync(
        engine: TouchEngine,
        renderer: PadRenderer,
        dtMs: Float,
        detectHaptic: Boolean,
        reduceMotion: Boolean = false,
    ) {
        val count = renderer.controlCount
        anyDirty = false
        needNextFrame = false
        shouldTriggerHaptic = false
        dirtyRect.setEmpty()

        val dpadStateBits = engine.state.buttons and DPAD_BITS_MASK
        var i = 0
        while (i < count) {
            val active = engine.isControlActive(i)
            if (detectHaptic && active && !prevActive[i]) shouldTriggerHaptic = true
            prevActive[i] = active

            val oldRaw = pressRaw[i]
            val target = if (active) 1f else 0f
            val newRaw = when {
                reduceMotion -> target
                active -> if (dtMs <= 0f) min(1f, oldRaw + 0.35f) else min(1f, oldRaw + dtMs / PadStrokeTokens.PRESS_IN_MS)
                else -> if (dtMs <= 0f) oldRaw else (oldRaw - dtMs / PadStrokeTokens.PRESS_OUT_MS).coerceAtLeast(0f)
            }
            pressRaw[i] = newRaw
            if (!reduceMotion && abs(newRaw - target) > 0.005f) needNextFrame = true
            if (active && isTurboControl[i]) needNextFrame = true

            val eased = 1f - (1f - newRaw) * (1f - newRaw)
            val bx = engine.getStickBaseX(i)
            val by = engine.getStickBaseY(i)
            val ox = engine.getStickOutX(i)
            val oy = engine.getStickOutY(i)
            val tv = engine.getTriggerValue(i)
            val db = if (active) dpadStateBits else 0

            val changed = newRaw != oldRaw ||
                bx != lastBx[i] || by != lastBy[i] ||
                ox != lastOx[i] || oy != lastOy[i] ||
                tv != lastTrig[i] || db != lastDpad[i]

            if (changed) {
                renderer.getControlDirtyBounds(i, scratchRect)
                unionDirty(scratchRect)
                renderer.setControlVisual(i, eased, bx, by, ox, oy, tv, db, isToggleControl[i] && active)
                renderer.getControlDirtyBounds(i, scratchRect)
                unionDirty(scratchRect)
                lastBx[i] = bx; lastBy[i] = by; lastOx[i] = ox; lastOy[i] = oy
                lastTrig[i] = tv; lastDpad[i] = db
                anyDirty = true
            }
            i++
        }
    }

    private fun unionDirty(rect: Rect) {
        if (rect.isEmpty) return
        if (dirtyRect.isEmpty) dirtyRect.set(rect) else dirtyRect.union(rect)
    }
}
