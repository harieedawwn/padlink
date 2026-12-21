package app.padlink.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class PlayArea(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
    val centerX: Float get() = left + width * 0.5f
    val centerY: Float get() = top + height * 0.5f
    val u: Float get() = min(width, height) / 100f
}

data class ControlRect(
    val cx: Float,
    val cy: Float,
    val w: Float,
    val h: Float,
    val isCircular: Boolean = false,
) {
    val left: Float get() = cx - w * 0.5f
    val top: Float get() = cy - h * 0.5f
    val right: Float get() = cx + w * 0.5f
    val bottom: Float get() = cy + h * 0.5f
    val radius: Float get() = min(w, h) * 0.5f

    fun contains(px: Float, py: Float): Boolean {
        if (isCircular) {
            val rx = (w * 0.5f).coerceAtLeast(0.001f)
            val ry = (h * 0.5f).coerceAtLeast(0.001f)
            val dx = (px - cx) / rx
            val dy = (py - cy) / ry
            return dx * dx + dy * dy <= 1f
        }
        return px >= left && px <= right && py >= top && py <= bottom
    }

    /** Distance in pixels from point to control edge (0 if inside). */
    fun distanceToEdge(px: Float, py: Float): Float {
        if (isCircular) {
            val d = hypot((px - cx).toDouble(), (py - cy).toDouble()).toFloat() - radius
            return max(0f, d)
        }
        val dx = max(0f, max(left - px, px - right))
        val dy = max(0f, max(top - py, py - bottom))
        return hypot(dx.toDouble(), dy.toDouble()).toFloat()
    }

    /** True if this control overlaps [other] (with optional [epsilon] tolerance). */
    fun overlaps(other: ControlRect, epsilon: Float = 0.01f): Boolean {
        if (isCircular && other.isCircular) {
            val dist = hypot((cx - other.cx).toDouble(), (cy - other.cy).toDouble()).toFloat()
            return dist < (radius + other.radius - epsilon)
        }
        if (isCircular) return circleOverlapsRect(this, other, epsilon)
        if (other.isCircular) return circleOverlapsRect(other, this, epsilon)
        return left < other.right - epsilon &&
            right > other.left + epsilon &&
            top < other.bottom - epsilon &&
            bottom > other.top + epsilon
    }

    companion object {
        private fun circleOverlapsRect(c: ControlRect, r: ControlRect, eps: Float): Boolean {
            val closestX = c.cx.coerceIn(r.left, r.right)
            val closestY = c.cy.coerceIn(r.top, r.bottom)
            val dist = hypot((c.cx - closestX).toDouble(), (c.cy - closestY).toDouble()).toFloat()
            return dist < (c.radius - eps)
        }
    }
}

data class AnchoredPosition(val anchor: String, val x: Float, val y: Float)

object Geometry {
    fun toRect(control: Control, area: PlayArea): ControlRect {
        val u = area.u
        val anchor = control.a
        val hChar = if (anchor.length == 2) anchor[0] else 'C'
        val vChar = if (anchor.length == 2) anchor[1] else 'C'

        val cx = when (hChar) {
            'L' -> area.left + control.x * u
            'R' -> area.right - control.x * u
            else -> area.centerX + control.x * u
        }
        val cy = when (vChar) {
            'T' -> area.top + control.y * u
            'B' -> area.bottom - control.y * u
            else -> area.centerY + control.y * u
        }
        val isCirc = control.kind == ControlKind.DPAD ||
            control.kind == ControlKind.STICK ||
            control.effectiveShape() == ControlShape.CIRCLE
        return ControlRect(cx = cx, cy = cy, w = control.w * u, h = control.h * u, isCircular = isCirc)
    }

    /** Picks the nearest anchor (L/C/R + T/C/B) for a centre point (cx, cy) and returns offsets in u. */
    fun nearestAnchor(cx: Float, cy: Float, area: PlayArea): AnchoredPosition {
        val u = if (area.u > 0f) area.u else 1f
        val dL = abs(cx - area.left)
        val dCX = abs(cx - area.centerX)
        val dR = abs(area.right - cx)
        val (hChar, ux) = when {
            dL <= dCX && dL <= dR -> 'L' to (cx - area.left) / u
            dR <= dCX && dR <= dL -> 'R' to (area.right - cx) / u
            else -> 'C' to (cx - area.centerX) / u
        }

        val dT = abs(cy - area.top)
        val dCY = abs(cy - area.centerY)
        val dB = abs(area.bottom - cy)
        val (vChar, uy) = when {
            dT <= dCY && dT <= dB -> 'T' to (cy - area.top) / u
            dB <= dCY && dB <= dT -> 'B' to (area.bottom - cy) / u
            else -> 'C' to (cy - area.centerY) / u
        }
        return AnchoredPosition("$hChar$vChar", ux, uy)
    }
}
