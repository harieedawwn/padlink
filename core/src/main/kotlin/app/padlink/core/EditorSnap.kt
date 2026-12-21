package app.padlink.core

import kotlin.math.abs
import kotlin.math.round

enum class SnapKind {
    CENTER,
    EDGE,
    MIRROR,
    GRID,
}

data class SnapGuide(
    val isVertical: Boolean,
    val positionPx: Float,
    val kind: SnapKind,
)

data class SnapResult(
    val cx: Float,
    val cy: Float,
    val guides: List<SnapGuide>,
)

/**
 * Pure snapping math for the Pad Editor:
 * snaps moved controls to other controls' centres, edges, mirror positions,
 * play-area centre lines, or a 2u grid.
 */
object EditorSnap {
    const val DEFAULT_GRID_U = 2f
    const val DEFAULT_THRESHOLD_U = 1.6f

    fun snapMove(
        rawCx: Float,
        rawCy: Float,
        wPx: Float,
        hPx: Float,
        others: List<ControlRect>,
        area: PlayArea,
        thresholdU: Float = DEFAULT_THRESHOLD_U,
        gridU: Float = DEFAULT_GRID_U,
    ): SnapResult {
        val u = area.u.coerceAtLeast(0.001f)
        val thresholdPx = thresholdU * u
        val halfW = wPx * 0.5f
        val halfH = hPx * 0.5f

        val clampedRawCx = rawCx.coerceIn(area.left + halfW.coerceAtMost(area.width * 0.5f), area.right - halfW.coerceAtMost(area.width * 0.5f))
        val clampedRawCy = rawCy.coerceIn(area.top + halfH.coerceAtMost(area.height * 0.5f), area.bottom - halfH.coerceAtMost(area.height * 0.5f))

        val xMatch = findBestAxisSnap(
            rawCenter = clampedRawCx,
            halfExtent = halfW,
            areaCenter = area.centerX,
            otherCenters = others.map { it.cx },
            otherMins = others.map { it.left },
            otherMaxs = others.map { it.right },
            thresholdPx = thresholdPx,
        )

        val yMatch = findBestAxisSnap(
            rawCenter = clampedRawCy,
            halfExtent = halfH,
            areaCenter = area.centerY,
            otherCenters = others.map { it.cy },
            otherMins = others.map { it.top },
            otherMaxs = others.map { it.bottom },
            thresholdPx = thresholdPx,
        )

        val guides = mutableListOf<SnapGuide>()
        val finalCx = if (xMatch != null) {
            guides.add(SnapGuide(isVertical = true, positionPx = xMatch.guidePos, kind = xMatch.kind))
            xMatch.snappedCenter
        } else {
            snapToGrid(clampedRawCx, area.left, gridU * u)
        }

        val finalCy = if (yMatch != null) {
            guides.add(SnapGuide(isVertical = false, positionPx = yMatch.guidePos, kind = yMatch.kind))
            yMatch.snappedCenter
        } else {
            snapToGrid(clampedRawCy, area.top, gridU * u)
        }

        return SnapResult(
            cx = finalCx.coerceIn(area.left, area.right),
            cy = finalCy.coerceIn(area.top, area.bottom),
            guides = guides,
        )
    }

    fun snapSizeU(rawU: Float, stepU: Float = 0.5f): Float {
        val clamped = rawU.coerceIn(LayoutCodec.MIN_CONTROL_SIZE, LayoutCodec.MAX_CONTROL_SIZE)
        if (stepU <= 0f) return clamped
        val snapped = round(clamped / stepU) * stepU
        return snapped.coerceIn(LayoutCodec.MIN_CONTROL_SIZE, LayoutCodec.MAX_CONTROL_SIZE)
    }

    private data class AxisMatch(
        val snappedCenter: Float,
        val guidePos: Float,
        val kind: SnapKind,
        val dist: Float,
    )

    private fun findBestAxisSnap(
        rawCenter: Float,
        halfExtent: Float,
        areaCenter: Float,
        otherCenters: List<Float>,
        otherMins: List<Float>,
        otherMaxs: List<Float>,
        thresholdPx: Float,
    ): AxisMatch? {
        var best: AxisMatch? = null

        fun consider(snappedCenter: Float, guidePos: Float, kind: SnapKind) {
            val d = abs(rawCenter - snappedCenter)
            if (d <= thresholdPx && (best == null || d < best!!.dist)) {
                best = AxisMatch(snappedCenter, guidePos, kind, d)
            }
        }

        // Play-area centre line
        consider(areaCenter, areaCenter, SnapKind.CENTER)

        for (i in otherCenters.indices) {
            val oc = otherCenters[i]
            val oMin = otherMins[i]
            val oMax = otherMaxs[i]

            // Centre alignment
            consider(oc, oc, SnapKind.CENTER)

            // Mirror position across play-area centre
            val mirror = 2f * areaCenter - oc
            consider(mirror, mirror, SnapKind.MIRROR)

            // Edge alignments: min-to-min, max-to-max, adjacent edges
            consider(oMin + halfExtent, oMin, SnapKind.EDGE)
            consider(oMax - halfExtent, oMax, SnapKind.EDGE)
            consider(oMax + halfExtent, oMax, SnapKind.EDGE)
            consider(oMin - halfExtent, oMin, SnapKind.EDGE)
        }
        return best
    }

    private fun snapToGrid(value: Float, origin: Float, stepPx: Float): Float {
        if (stepPx <= 0f) return value
        return origin + round((value - origin) / stepPx) * stepPx
    }
}
