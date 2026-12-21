package app.padlink.core

/**
 * Precomputed, allocation-free control geometry and hit-testing table for [TouchEngine].
 */
internal class TouchField {
    companion object {
        const val MAX_CONTROLS = LayoutCodec.MAX_CONTROLS_PER_ORIENTATION
        const val SNAP_MARGIN_U = 3f
    }

    var count: Int = 0
        private set
    var area: PlayArea = PlayArea(0f, 0f, 100f, 100f)
        private set

    val controls = arrayOfNulls<Control>(MAX_CONTROLS)
    val rects = arrayOfNulls<ControlRect>(MAX_CONTROLS)
    val modes = arrayOfNulls<ControlMode>(MAX_CONTROLS)
    val btnMasks = IntArray(MAX_CONTROLS)
    val hasLtAction = BooleanArray(MAX_CONTROLS)
    val hasRtAction = BooleanArray(MAX_CONTROLS)
    val deadZones = FloatArray(MAX_CONTROLS)
    val curves = FloatArray(MAX_CONTROLS)
    val stickComps = FloatArray(MAX_CONTROLS)

    fun load(list: List<Control>, playArea: PlayArea, stickCompL: Float = 0f, stickCompR: Float = 0f) {
        area = playArea
        count = list.size.coerceAtMost(MAX_CONTROLS)
        val compL = stickCompL.coerceIn(0f, Layout.MAX_STICK_COMP)
        val compR = stickCompR.coerceIn(0f, Layout.MAX_STICK_COMP)
        for (i in 0 until count) {
            val c = list[i]
            controls[i] = c
            rects[i] = Geometry.toRect(c, playArea)
            modes[i] = c.effectiveMode()
            deadZones[i] = c.effectiveDeadZone()
            curves[i] = c.effectiveCurve()
            stickComps[i] = if (c.side == StickSide.R) compR else compL
            var mask = 0
            var lt = false
            var rt = false
            val acts = c.actions
            if (acts != null) {
                for (aIdx in acts.indices) {
                    when (val act = acts[aIdx]) {
                        Action.LT -> lt = true
                        Action.RT -> rt = true
                        else -> mask = mask or act.btnBit
                    }
                }
            }
            btnMasks[i] = mask
            hasLtAction[i] = lt
            hasRtAction[i] = rt
        }
    }

    fun isPlainButton(ci: Int): Boolean =
        controls[ci]?.kind == ControlKind.BUTTON && modes[ci] == ControlMode.HOLD

    fun hitTest(x: Float, y: Float): Int {
        val contained = hitTestContained(x, y)
        if (contained >= 0) return contained
        val maxDist = SNAP_MARGIN_U * area.u
        var best = -1
        var bestDist = maxDist
        for (i in count - 1 downTo 0) {
            val d = rects[i]!!.distanceToEdge(x, y)
            if (d <= maxDist && (best < 0 || d < bestDist)) {
                best = i
                bestDist = d
            }
        }
        return best
    }

    fun hitTestContained(x: Float, y: Float): Int {
        for (i in count - 1 downTo 0) {
            if (rects[i]!!.contains(x, y)) return i
        }
        return -1
    }
}
