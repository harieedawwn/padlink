package app.padlink.core

import kotlin.math.hypot

enum class TouchPhase { DOWN, MOVE, UP, CANCEL }

/**
 * Zero-allocation multi-touch engine for PadLink.
 * Supports up to 10 fingers, multi-finger hold, button rolling, 8-way D-pad with hysteresis,
 * floating sticks, slide/tap triggers, toggle and 12 Hz turbo buttons.
 */
class TouchEngine {
    companion object {
        const val MAX_POINTERS = 10
        const val TURBO_HALF_PERIOD_MS = 42L // ~12 Hz (84 ms period)
    }

    val state: PadState = PadState()

    private val field = TouchField()
    private var floatingSticks = false

    private val pressCount = IntArray(TouchField.MAX_CONTROLS)
    private val toggled = BooleanArray(TouchField.MAX_CONTROLS)
    private val turboStartMs = LongArray(TouchField.MAX_CONTROLS)
    private val dpadSector = IntArray(TouchField.MAX_CONTROLS) { -1 }
    private val stickBaseX = FloatArray(TouchField.MAX_CONTROLS)
    private val stickBaseY = FloatArray(TouchField.MAX_CONTROLS)
    private val stickOutX = FloatArray(TouchField.MAX_CONTROLS)
    private val stickOutY = FloatArray(TouchField.MAX_CONTROLS)
    private val triggerVal = FloatArray(TouchField.MAX_CONTROLS)

    private val ptrId = IntArray(MAX_POINTERS) { -1 }
    private val ptrControl = IntArray(MAX_POINTERS) { -1 }
    private val ptrStartedOnPlainBtn = BooleanArray(MAX_POINTERS)
    private val stickScratch = FloatArray(2)

    fun setControls(
        list: List<Control>,
        playArea: PlayArea,
        floating: Boolean = false,
        stickCompL: Float = 0f,
        stickCompR: Float = 0f,
    ) {
        floatingSticks = floating
        field.load(list, playArea, stickCompL = stickCompL, stickCompR = stickCompR)
        cancelAll()
    }

    fun onEvent(pointerId: Int, phase: TouchPhase, x: Float, y: Float, nowMs: Long = 0L) {
        when (phase) {
            TouchPhase.CANCEL -> {
                cancelAll()
                return
            }
            TouchPhase.DOWN -> handleDown(pointerId, x, y, nowMs)
            TouchPhase.MOVE -> handleMove(pointerId, x, y)
            TouchPhase.UP -> handleUp(pointerId)
        }
        recomputeState(nowMs)
    }

    fun tick(nowMs: Long) {
        recomputeState(nowMs)
    }

    fun cancelAll() {
        for (p in 0 until MAX_POINTERS) {
            ptrId[p] = -1
            ptrControl[p] = -1
            ptrStartedOnPlainBtn[p] = false
        }
        for (i in 0 until field.count) {
            pressCount[i] = 0
            toggled[i] = false
            dpadSector[i] = -1
            stickOutX[i] = 0f
            stickOutY[i] = 0f
            triggerVal[i] = 0f
            val r = field.rects[i]
            if (r != null) {
                stickBaseX[i] = r.cx
                stickBaseY[i] = r.cy
            }
        }
        state.reset()
    }

    fun isControlActive(index: Int): Boolean =
        index in 0 until field.count && (pressCount[index] > 0 || toggled[index])

    fun getStickBaseX(index: Int): Float = if (index in 0 until field.count) stickBaseX[index] else 0f
    fun getStickBaseY(index: Int): Float = if (index in 0 until field.count) stickBaseY[index] else 0f
    fun getStickOutX(index: Int): Float = if (index in 0 until field.count) stickOutX[index] else 0f
    fun getStickOutY(index: Int): Float = if (index in 0 until field.count) stickOutY[index] else 0f
    fun getTriggerValue(index: Int): Float = if (index in 0 until field.count) triggerVal[index] else 0f

    private fun handleDown(pointerId: Int, x: Float, y: Float, nowMs: Long) {
        val existing = findPointerSlot(pointerId)
        val slot = if (existing >= 0) existing else findFreePointerSlot()
        if (slot < 0) return

        val hit = field.hitTest(x, y)
        if (hit < 0) return

        if (existing >= 0 && ptrControl[existing] >= 0) {
            releaseControl(ptrControl[existing])
        }
        ptrId[slot] = pointerId
        ptrControl[slot] = hit
        ptrStartedOnPlainBtn[slot] = field.isPlainButton(hit)

        val wasZero = pressCount[hit] == 0
        pressCount[hit]++

        when (field.controls[hit]!!.kind) {
            ControlKind.BUTTON -> if (wasZero) {
                when (field.modes[hit]) {
                    ControlMode.TOGGLE -> toggled[hit] = !toggled[hit]
                    ControlMode.TURBO -> turboStartMs[hit] = nowMs
                    else -> Unit
                }
            }
            ControlKind.STICK -> {
                val r = field.rects[hit]!!
                if (wasZero) {
                    stickBaseX[hit] = if (floatingSticks) x else r.cx
                    stickBaseY[hit] = if (floatingSticks) y else r.cy
                }
                updateStick(hit, x, y)
            }
            ControlKind.DPAD -> updateDpad(hit, x, y)
            ControlKind.TRIGGER -> updateTrigger(hit, x, y)
        }
    }

    private fun handleMove(pointerId: Int, x: Float, y: Float) {
        val slot = findPointerSlot(pointerId)
        if (slot < 0) return
        val ci = ptrControl[slot]
        if (ci < 0) return

        when (field.controls[ci]!!.kind) {
            ControlKind.BUTTON -> {
                if (ptrStartedOnPlainBtn[slot]) {
                    val newHit = field.hitTestContained(x, y)
                    if (newHit >= 0 && newHit != ci && field.isPlainButton(newHit)) {
                        releaseControl(ci)
                        ptrControl[slot] = newHit
                        pressCount[newHit]++
                    }
                }
            }
            ControlKind.STICK -> updateStick(ci, x, y)
            ControlKind.DPAD -> updateDpad(ci, x, y)
            ControlKind.TRIGGER -> updateTrigger(ci, x, y)
        }
    }

    private fun handleUp(pointerId: Int) {
        val slot = findPointerSlot(pointerId)
        if (slot < 0) return
        val ci = ptrControl[slot]
        ptrId[slot] = -1
        ptrControl[slot] = -1
        ptrStartedOnPlainBtn[slot] = false
        if (ci >= 0) releaseControl(ci)
    }

    private fun releaseControl(ci: Int) {
        if (pressCount[ci] > 0) pressCount[ci]--
        if (pressCount[ci] == 0) {
            when (field.controls[ci]?.kind) {
                ControlKind.DPAD -> dpadSector[ci] = -1
                ControlKind.STICK -> {
                    stickOutX[ci] = 0f
                    stickOutY[ci] = 0f
                    val r = field.rects[ci]
                    if (r != null) {
                        stickBaseX[ci] = r.cx
                        stickBaseY[ci] = r.cy
                    }
                }
                ControlKind.TRIGGER -> triggerVal[ci] = 0f
                else -> Unit
            }
        }
    }

    private fun updateStick(ci: Int, x: Float, y: Float) {
        val r = field.rects[ci]!!
        if (floatingSticks) {
            val fullTravel = 0.5f * r.w * Curves.STICK_TRAVEL_RATIO
            val dx = x - stickBaseX[ci]
            val dy = y - stickBaseY[ci]
            val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            if (dist > fullTravel && dist > 1e-4f) {
                val pull = (dist - fullTravel) / dist
                val a = field.area
                stickBaseX[ci] = (stickBaseX[ci] + dx * pull).coerceIn(a.left, a.right)
                stickBaseY[ci] = (stickBaseY[ci] + dy * pull).coerceIn(a.top, a.bottom)
            }
        }
        Curves.evalStick(
            dxPx = x - stickBaseX[ci],
            dyPx = y - stickBaseY[ci],
            controlWidthPx = r.w,
            deadZone = field.deadZones[ci],
            curve = field.curves[ci],
            out = stickScratch,
            compensation = field.stickComps[ci],
        )
        stickOutX[ci] = stickScratch[0]
        stickOutY[ci] = stickScratch[1]
    }

    private fun updateDpad(ci: Int, x: Float, y: Float) {
        val r = field.rects[ci]!!
        dpadSector[ci] = Curves.evalDpadSector(x - r.cx, y - r.cy, r.radius, dpadSector[ci])
    }

    private fun updateTrigger(ci: Int, x: Float, y: Float) {
        val r = field.rects[ci]!!
        triggerVal[ci] = when (field.modes[ci]) {
            ControlMode.SLIDE -> Curves.evalSlideTrigger(x, y, r, inverted = false)
            ControlMode.SLIDE_INV -> Curves.evalSlideTrigger(x, y, r, inverted = true)
            else -> 1f
        }
    }

    private fun recomputeState(nowMs: Long) {
        var buttons = 0
        var lt = 0f
        var rt = 0f
        var lx = 0f
        var ly = 0f
        var rx = 0f
        var ry = 0f

        for (i in 0 until field.count) {
            val c = field.controls[i] ?: continue
            when (c.kind) {
                ControlKind.BUTTON -> {
                    val active = when (field.modes[i]) {
                        ControlMode.TOGGLE -> toggled[i]
                        ControlMode.TURBO -> pressCount[i] > 0 &&
                            (((nowMs - turboStartMs[i]).coerceAtLeast(0L) / TURBO_HALF_PERIOD_MS) % 2L == 0L)
                        else -> pressCount[i] > 0
                    }
                    if (active) {
                        buttons = buttons or field.btnMasks[i]
                        if (field.hasLtAction[i]) lt = 1f
                        if (field.hasRtAction[i]) rt = 1f
                    }
                }
                ControlKind.DPAD -> if (pressCount[i] > 0) {
                    buttons = buttons or Curves.sectorToBtnBits(dpadSector[i])
                }
                ControlKind.STICK -> if (pressCount[i] > 0) {
                    if (c.side == StickSide.R) {
                        rx = stickOutX[i]; ry = stickOutY[i]
                    } else {
                        lx = stickOutX[i]; ly = stickOutY[i]
                    }
                }
                ControlKind.TRIGGER -> if (pressCount[i] > 0) {
                    val v = triggerVal[i]
                    if (field.hasLtAction[i] && v > lt) lt = v
                    if (field.hasRtAction[i] && v > rt) rt = v
                    if (v > 0f && field.btnMasks[i] != 0) buttons = buttons or field.btnMasks[i]
                }
            }
        }
        state.buttons = buttons
        state.lt = lt
        state.rt = rt
        state.lx = lx
        state.ly = ly
        state.rx = rx
        state.ry = ry
    }

    private fun findPointerSlot(pointerId: Int): Int {
        for (p in 0 until MAX_POINTERS) if (ptrId[p] == pointerId) return p
        return -1
    }

    private fun findFreePointerSlot(): Int {
        for (p in 0 until MAX_POINTERS) if (ptrId[p] == -1) return p
        return -1
    }
}
