package app.padlink.core

import kotlin.math.min

enum class InspectorDock {
    LEFT,
    RIGHT,
    TOP,
    BOTTOM,
}

data class InspectorPlacement(
    val dock: InspectorDock,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)

    fun overlaps(rect: ControlRect, epsilon: Float = 0.01f): Boolean =
        left < rect.right - epsilon &&
            right > rect.left + epsilon &&
            top < rect.bottom - epsilon &&
            bottom > rect.top + epsilon
}

/**
 * Pure placement & orientation-conversion helpers used by [EditorEngine].
 */
object EditorPlacement {
    fun uniqueId(base: String, existing: List<Control>): String {
        val ids = existing.mapTo(HashSet()) { it.id }
        if (base !in ids) return base
        var n = 2
        while ("${base}_$n" in ids) n++
        return "${base}_$n"
    }

    fun findOpenSpot(existing: List<Control>, wU: Float, hU: Float, area: PlayArea): AnchoredPosition {
        val rects = existing.map { Geometry.toRect(it, area) }
        val u = area.u.coerceAtLeast(1f)
        val candidates = listOf(
            0f to 0f, -18f to 0f, 18f to 0f, 0f to -18f, 0f to 18f,
            -28f to -16f, 28f to -16f, -28f to 16f, 28f to 16f,
        )
        for ((dx, dy) in candidates) {
            val cx = (area.centerX + dx * u).coerceIn(area.left + wU * u * 0.5f, area.right - wU * u * 0.5f)
            val cy = (area.centerY + dy * u).coerceIn(area.top + hU * u * 0.5f, area.bottom - hU * u * 0.5f)
            val probe = ControlRect(cx, cy, wU * u, hU * u)
            if (rects.none { it.overlaps(probe) }) {
                return Geometry.nearestAnchor(cx, cy, area)
            }
        }
        return Geometry.nearestAnchor(area.centerX, area.centerY, area)
    }

    fun convertControls(srcControls: List<Control>, targetIsLandscape: Boolean): List<Control> {
        val srcLandscape = !targetIsLandscape
        val srcArea = if (srcLandscape) PlayArea(0f, 0f, 195f, 100f) else PlayArea(0f, 0f, 100f, 195f)
        val dstArea = if (targetIsLandscape) PlayArea(0f, 0f, 195f, 100f) else PlayArea(0f, 0f, 100f, 195f)

        return srcControls.take(LayoutCodec.MAX_CONTROLS_PER_ORIENTATION).map { c ->
            val r = Geometry.toRect(c, srcArea)
            val nx = ((r.cx - srcArea.left) / srcArea.width).coerceIn(0.05f, 0.95f)
            val ny = ((r.cy - srcArea.top) / srcArea.height).coerceIn(0.05f, 0.95f)
            val targetCx = dstArea.left + nx * dstArea.width
            val targetCy = if (!targetIsLandscape) {
                dstArea.top + (0.35f + ny * 0.60f) * dstArea.height
            } else {
                dstArea.top + ny * dstArea.height
            }
            val pos = Geometry.nearestAnchor(targetCx, targetCy, dstArea)
            c.copy(a = pos.anchor, x = pos.x, y = pos.y)
        }
    }

    /**
     * Computes a non-overlapping dock rectangle for the inspector panel.
     * Guarantees zero overlap with [selectedRect] in both orientations (including 360x640 dp).
     */
    fun computeInspectorPlacement(
        selectedRect: ControlRect,
        area: PlayArea,
        isLandscape: Boolean,
        preferredExtentPx: Float,
        marginPx: Float,
    ): InspectorPlacement {
        if (isLandscape) {
            val spaceRight = (area.right - selectedRect.right - marginPx).coerceAtLeast(0f)
            val spaceLeft = (selectedRect.left - area.left - marginPx).coerceAtLeast(0f)
            val dockRight = if (selectedRect.cx < area.centerX) spaceRight >= spaceLeft * 0.6f else spaceRight > spaceLeft
            return if (dockRight) {
                val width = min(preferredExtentPx, spaceRight)
                InspectorPlacement(InspectorDock.RIGHT, area.right - width, area.top, area.right, area.bottom)
            } else {
                val width = min(preferredExtentPx, spaceLeft)
                InspectorPlacement(InspectorDock.LEFT, area.left, area.top, area.left + width, area.bottom)
            }
        } else {
            val spaceBottom = (area.bottom - selectedRect.bottom - marginPx).coerceAtLeast(0f)
            val spaceTop = (selectedRect.top - area.top - marginPx).coerceAtLeast(0f)
            val dockBottom = if (selectedRect.cy < area.centerY) spaceBottom >= spaceTop * 0.6f else spaceBottom > spaceTop
            return if (dockBottom) {
                val height = min(preferredExtentPx, spaceBottom)
                InspectorPlacement(InspectorDock.BOTTOM, area.left, area.bottom - height, area.right, area.bottom)
            } else {
                val height = min(preferredExtentPx, spaceTop)
                InspectorPlacement(InspectorDock.TOP, area.left, area.top, area.right, area.top + height)
            }
        }
    }
}
