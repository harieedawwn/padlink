package app.padlink.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow

/** Zero-allocation math curves for sticks, triggers, and 8-way D-pad. */
object Curves {
    const val STICK_TRAVEL_RATIO = 0.75f
    const val TRIGGER_MARGIN = 0.08f
    const val DPAD_DEAD_CENTRE_RATIO = 0.20f
    const val DPAD_HYSTERESIS_DEG = 5.0f

    /**
     * Evaluates a stick deflection.
     * Screen coordinates have +y down; output has +y UP.
     * Writes result into [out] at [outOffset] (x) and [outOffset + 1] (y).
     */
    fun evalStick(
        dxPx: Float,
        dyPx: Float,
        controlWidthPx: Float,
        deadZone: Float,
        curve: Float,
        out: FloatArray,
        outOffset: Int = 0,
        compensation: Float = 0f,
    ) {
        val fullTravel = 0.5f * controlWidthPx * STICK_TRAVEL_RATIO
        if (fullTravel <= 0f) {
            out[outOffset] = 0f
            out[outOffset + 1] = 0f
            return
        }
        var nx = dxPx / fullTravel
        var ny = -dyPx / fullTravel
        var mag = hypot(nx.toDouble(), ny.toDouble()).toFloat()
        if (mag > 1f) {
            nx /= mag
            ny /= mag
            mag = 1f
        }
        val dz = deadZone.coerceIn(0f, 0.5f)
        if (mag <= dz || mag <= 1e-6f) {
            out[outOffset] = 0f
            out[outOffset + 1] = 0f
            return
        }
        val ux = nx / mag
        val uy = ny / mag
        val rescaled = ((mag - dz) / (1f - dz)).coerceIn(0f, 1f)
        val c = curve.coerceIn(0.5f, 2.5f)
        val shaped = if (c == 1.0f) rescaled else rescaled.toDouble().pow(c.toDouble()).toFloat()
        val comp = compensation.coerceIn(0f, Layout.MAX_STICK_COMP)
        val finalMag = when {
            shaped <= 0f -> 0f
            comp > 0f -> (comp + (1f - comp) * shaped).coerceIn(0f, 1f)
            else -> shaped
        }
        out[outOffset] = (ux * finalMag).coerceIn(-1f, 1f)
        out[outOffset + 1] = (uy * finalMag).coerceIn(-1f, 1f)
    }

    /**
     * Evaluates a slide trigger value in 0..1 along the control's long axis
     * with 8% margin at both ends. Vertical: 0 at bottom, 1 at top.
     */
    fun evalSlideTrigger(
        px: Float,
        py: Float,
        rect: ControlRect,
        inverted: Boolean,
    ): Float {
        val raw = if (rect.h >= rect.w) {
            if (rect.h <= 0f) 0f else (rect.bottom - py) / rect.h
        } else {
            if (rect.w <= 0f) 0f else (px - rect.left) / rect.w
        }
        val span = 1f - 2f * TRIGGER_MARGIN
        val norm = ((raw - TRIGGER_MARGIN) / span).coerceIn(0f, 1f)
        return if (inverted) 1f - norm else norm
    }

    /**
     * Evaluates an 8-way D-pad direction index (0..7 clockwise from UP, or -1 for neutral).
     * Dead centre: 20% of radius. Hysteresis: 5° at sector borders.
     */
    fun evalDpadSector(
        dxPx: Float,
        dyPx: Float,
        radiusPx: Float,
        prevSector: Int,
    ): Int {
        val dist = hypot(dxPx.toDouble(), dyPx.toDouble()).toFloat()
        if (radiusPx <= 0f || dist < radiusPx * DPAD_DEAD_CENTRE_RATIO) {
            return -1
        }
        // Clockwise angle from UP (+y is down in screen space, so up = -dyPx)
        var deg = (atan2(dxPx.toDouble(), (-dyPx).toDouble()) * (180.0 / PI)).toFloat()
        if (deg < 0f) deg += 360f

        if (prevSector in 0..7) {
            val prevCenter = prevSector * 45f
            val delta = abs(shortestAngleDiff(deg, prevCenter))
            if (delta <= 22.5f + DPAD_HYSTERESIS_DEG) {
                return prevSector
            }
        }
        return (((deg + 22.5f) % 360f) / 45f).toInt().coerceIn(0, 7)
    }

    /** Converts sector 0..7 (clockwise from UP) to XInput D-pad bits. */
    fun sectorToBtnBits(sector: Int): Int = when (sector) {
        0 -> Btn.UP
        1 -> Btn.UP or Btn.RIGHT
        2 -> Btn.RIGHT
        3 -> Btn.DOWN or Btn.RIGHT
        4 -> Btn.DOWN
        5 -> Btn.DOWN or Btn.LEFT
        6 -> Btn.LEFT
        7 -> Btn.UP or Btn.LEFT
        else -> 0
    }

    private fun shortestAngleDiff(a: Float, b: Float): Float {
        var d = (a - b) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }
}
