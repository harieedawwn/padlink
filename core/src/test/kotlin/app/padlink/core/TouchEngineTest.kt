package app.padlink.core

import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TouchEngineTest {
    private val area = PlayArea(0f, 0f, 1000f, 500f) // u = 5px

    private fun testControls() = listOf(
        Control(id = "a", kind = ControlKind.BUTTON, actions = listOf(Action.A), a = "RB", x = 30f, y = 30f, w = 20f, h = 20f),
        Control(id = "b", kind = ControlKind.BUTTON, actions = listOf(Action.B), a = "RB", x = 10f, y = 30f, w = 20f, h = 20f),
        Control(id = "x", kind = ControlKind.BUTTON, actions = listOf(Action.X), a = "RB", x = 50f, y = 30f, w = 20f, h = 20f),
        Control(id = "dpad", kind = ControlKind.DPAD, a = "LB", x = 30f, y = 30f, w = 40f, h = 40f),
        Control(id = "stick_l", kind = ControlKind.STICK, side = StickSide.L, a = "LT", x = 30f, y = 30f, w = 40f, h = 40f, dz = 0.1f, curve = 1.0f),
        Control(id = "lt", kind = ControlKind.TRIGGER, actions = listOf(Action.LT), a = "CT", x = -15f, y = 35f, w = 18f, h = 50f, shape = ControlShape.PILL, mode = ControlMode.SLIDE),
        Control(id = "rt", kind = ControlKind.TRIGGER, actions = listOf(Action.RT), a = "CT", x = 15f, y = 35f, w = 18f, h = 50f, shape = ControlShape.PILL, mode = ControlMode.SLIDE_INV),
    )

    @Test
    fun fiveFingersAtOnce() {
        val controls = testControls()
        val engine = TouchEngine().apply { setControls(controls, area) }
        val rA = Geometry.toRect(controls[0], area)
        val rB = Geometry.toRect(controls[1], area)
        val rX = Geometry.toRect(controls[2], area)
        val rDpad = Geometry.toRect(controls[3], area)
        val rStick = Geometry.toRect(controls[4], area)

        engine.onEvent(1, TouchPhase.DOWN, rA.cx, rA.cy)
        engine.onEvent(2, TouchPhase.DOWN, rB.cx, rB.cy)
        engine.onEvent(3, TouchPhase.DOWN, rX.cx, rX.cy)
        engine.onEvent(4, TouchPhase.DOWN, rDpad.cx, rDpad.cy - rDpad.radius * 0.6f) // UP
        engine.onEvent(5, TouchPhase.DOWN, rStick.cx + rStick.w * 0.5f, rStick.cy) // right full

        assertTrue(engine.state.isPressed(Btn.A))
        assertTrue(engine.state.isPressed(Btn.B))
        assertTrue(engine.state.isPressed(Btn.X))
        assertTrue(engine.state.isPressed(Btn.UP))
        assertEquals(1f, engine.state.lx, 0.01f)
    }

    @Test
    fun twoFingersOnOneButtonReleasedOnlyWhenLastLifts() {
        val controls = testControls()
        val engine = TouchEngine().apply { setControls(controls, area) }
        val rA = Geometry.toRect(controls[0], area)

        engine.onEvent(1, TouchPhase.DOWN, rA.cx - 5f, rA.cy)
        engine.onEvent(2, TouchPhase.DOWN, rA.cx + 5f, rA.cy)
        assertTrue(engine.state.isPressed(Btn.A))

        engine.onEvent(1, TouchPhase.UP, rA.cx - 5f, rA.cy)
        assertTrue(engine.state.isPressed(Btn.A), "Still held by finger 2")

        engine.onEvent(2, TouchPhase.UP, rA.cx + 5f, rA.cy)
        assertFalse(engine.state.isPressed(Btn.A))
    }

    @Test
    fun rollingFromAToBReleasesAAndPressesB() {
        val controls = testControls()
        val engine = TouchEngine().apply { setControls(controls, area) }
        val rA = Geometry.toRect(controls[0], area)
        val rB = Geometry.toRect(controls[1], area)

        engine.onEvent(1, TouchPhase.DOWN, rA.cx, rA.cy)
        assertTrue(engine.state.isPressed(Btn.A))
        assertFalse(engine.state.isPressed(Btn.B))

        engine.onEvent(1, TouchPhase.MOVE, rB.cx, rB.cy)
        assertFalse(engine.state.isPressed(Btn.A))
        assertTrue(engine.state.isPressed(Btn.B))

        engine.onEvent(1, TouchPhase.UP, rB.cx, rB.cy)
        assertFalse(engine.state.isPressed(Btn.B))
    }

    @Test
    fun dpadDiagonalsAndHysteresis() {
        val controls = testControls()
        val engine = TouchEngine().apply { setControls(controls, area) }
        val rDpad = Geometry.toRect(controls[3], area)
        val dist = rDpad.radius * 0.7f

        // Dead centre: within 20% radius -> neutral
        engine.onEvent(1, TouchPhase.DOWN, rDpad.cx + rDpad.radius * 0.1f, rDpad.cy)
        assertEquals(0, engine.state.buttons)

        // Move to 45 deg (UP-RIGHT)
        fun ptAtDeg(degClockwiseFromUp: Double): Pair<Float, Float> {
            val rad = Math.toRadians(degClockwiseFromUp)
            val px = rDpad.cx + (sin(rad) * dist).toFloat()
            val py = rDpad.cy - (cos(rad) * dist).toFloat()
            return px to py
        }

        val (urX, urY) = ptAtDeg(45.0)
        engine.onEvent(1, TouchPhase.MOVE, urX, urY)
        assertEquals(Btn.UP or Btn.RIGHT, engine.state.buttons)

        // Move to 69 deg (border is 67.5, within +5 deg hysteresis = 72.5 -> stays UP-RIGHT)
        val (hystX, hystY) = ptAtDeg(69.0)
        engine.onEvent(1, TouchPhase.MOVE, hystX, hystY)
        assertEquals(Btn.UP or Btn.RIGHT, engine.state.buttons)

        // Move past hysteresis to 74 deg -> switches to RIGHT
        val (rX, rY) = ptAtDeg(74.0)
        engine.onEvent(1, TouchPhase.MOVE, rX, rY)
        assertEquals(Btn.RIGHT, engine.state.buttons)
    }

    @Test
    fun stickClipAndDeadZone() {
        val controls = testControls()
        val engine = TouchEngine().apply { setControls(controls, area) }
        val rStick = Geometry.toRect(controls[4], area)
        val fullTravel = 0.5f * rStick.w * Curves.STICK_TRAVEL_RATIO

        // Inside dead zone (dz = 0.1) -> 0
        engine.onEvent(1, TouchPhase.DOWN, rStick.cx + fullTravel * 0.08f, rStick.cy)
        assertEquals(0f, engine.state.lx, 0.001f)
        assertEquals(0f, engine.state.ly, 0.001f)

        // Halfway past dead zone: mag = 0.55 -> (0.55 - 0.1) / 0.9 = 0.5
        engine.onEvent(1, TouchPhase.MOVE, rStick.cx + fullTravel * 0.55f, rStick.cy)
        assertEquals(0.5f, engine.state.lx, 0.01f)

        // Way outside circle diagonally -> clipped to unit circle (length = 1)
        engine.onEvent(1, TouchPhase.MOVE, rStick.cx + fullTravel * 3f, rStick.cy - fullTravel * 3f)
        val mag = kotlin.math.hypot(engine.state.lx.toDouble(), engine.state.ly.toDouble()).toFloat()
        assertEquals(1f, mag, 0.01f)
        assertTrue(engine.state.lx > 0.6f && engine.state.ly > 0.6f)
    }

    @Test
    fun slideTriggerBothWays() {
        val controls = testControls()
        val engine = TouchEngine().apply { setControls(controls, area) }
        val rLt = Geometry.toRect(controls[5], area) // slide: bottom=0, top=1
        val rRt = Geometry.toRect(controls[6], area) // slideInv: bottom=1, top=0

        // LT at bottom edge -> 0
        engine.onEvent(1, TouchPhase.DOWN, rLt.cx, rLt.bottom - 1f)
        assertEquals(0f, engine.state.lt, 0.01f)
        // LT at middle -> 0.5
        engine.onEvent(1, TouchPhase.MOVE, rLt.cx, rLt.cy)
        assertEquals(0.5f, engine.state.lt, 0.01f)
        // LT at top -> 1
        engine.onEvent(1, TouchPhase.MOVE, rLt.cx, rLt.top + 1f)
        assertEquals(1f, engine.state.lt, 0.01f)

        // RT inverted: bottom -> 1, top -> 0
        engine.onEvent(2, TouchPhase.DOWN, rRt.cx, rRt.bottom - 1f)
        assertEquals(1f, engine.state.rt, 0.01f)
        engine.onEvent(2, TouchPhase.MOVE, rRt.cx, rRt.top + 1f)
        assertEquals(0f, engine.state.rt, 0.01f)

        engine.onEvent(1, TouchPhase.UP, rLt.cx, rLt.top)
        engine.onEvent(2, TouchPhase.UP, rRt.cx, rRt.top)
        assertEquals(0f, engine.state.lt, 0.001f)
        assertEquals(0f, engine.state.rt, 0.001f)
    }

    @Test
    fun cancelAllResetsToExactNeutral() {
        val controls = testControls()
        val engine = TouchEngine().apply { setControls(controls, area) }
        val rA = Geometry.toRect(controls[0], area)
        val rStick = Geometry.toRect(controls[4], area)
        val rLt = Geometry.toRect(controls[5], area)

        engine.onEvent(1, TouchPhase.DOWN, rA.cx, rA.cy)
        engine.onEvent(2, TouchPhase.DOWN, rStick.cx + 100f, rStick.cy - 100f)
        engine.onEvent(3, TouchPhase.DOWN, rLt.cx, rLt.top + 1f)
        assertFalse(engine.state.isNeutral())

        engine.cancelAll()
        assertTrue(engine.state.isNeutral())
    }

    @Test
    fun toggleTurboAndFloatingStickEdgeCases() {
        val controls = listOf(
            Control(id = "tog", kind = ControlKind.BUTTON, actions = listOf(Action.A), a = "RB", x = 20f, y = 20f, w = 20f, h = 20f, mode = ControlMode.TOGGLE),
            Control(id = "trb", kind = ControlKind.BUTTON, actions = listOf(Action.B), a = "RB", x = 50f, y = 20f, w = 20f, h = 20f, mode = ControlMode.TURBO),
            Control(id = "fs", kind = ControlKind.STICK, side = StickSide.L, a = "LB", x = 30f, y = 30f, w = 40f, h = 40f, dz = 0.08f, curve = 1.0f),
        )
        val engine = TouchEngine().apply { setControls(controls, area, floating = true) }
        val rTog = Geometry.toRect(controls[0], area)
        val rTrb = Geometry.toRect(controls[1], area)
        val rStick = Geometry.toRect(controls[2], area)

        // Toggle stays on after release, turns off on cancelAll
        engine.onEvent(1, TouchPhase.DOWN, rTog.cx, rTog.cy, nowMs = 0L)
        engine.onEvent(1, TouchPhase.UP, rTog.cx, rTog.cy, nowMs = 10L)
        assertTrue(engine.state.isPressed(Btn.A))

        // Turbo pulses at ~12 Hz (half period 42 ms)
        engine.onEvent(2, TouchPhase.DOWN, rTrb.cx, rTrb.cy, nowMs = 100L)
        assertTrue(engine.state.isPressed(Btn.B))
        engine.tick(145L)
        assertFalse(engine.state.isPressed(Btn.B))
        engine.tick(190L)
        assertTrue(engine.state.isPressed(Btn.B))

        // Floating stick centres at touch-down point and drags when moving past full travel
        val startX = rStick.cx - 20f
        engine.onEvent(3, TouchPhase.DOWN, startX, rStick.cy, nowMs = 200L)
        assertEquals(0f, engine.state.lx, 0.001f)
        assertEquals(startX, engine.getStickBaseX(2), 0.01f)
        val fullTravel = 0.5f * rStick.w * Curves.STICK_TRAVEL_RATIO
        engine.onEvent(3, TouchPhase.MOVE, startX + fullTravel + 40f, rStick.cy, nowMs = 210L)
        assertEquals(1f, engine.state.lx, 0.01f)
        assertTrue(engine.getStickBaseX(2) > startX + 35f)

        engine.cancelAll()
        assertTrue(engine.state.isNeutral())
    }

    @Test
    fun defaultDeadZoneIs008AndSavedDzIsPreserved() {
        val stickDefault = Control(id = "s1", kind = ControlKind.STICK, side = StickSide.L, a = "LB", x = 30f, y = 30f, w = 40f, h = 40f)
        val stickSaved = stickDefault.copy(id = "s2", dz = 0.12f)
        assertEquals(0.08f, stickDefault.effectiveDeadZone(), 0.0001f)
        assertEquals(0.12f, stickSaved.effectiveDeadZone(), 0.0001f)

        val engine = TouchEngine().apply { setControls(listOf(stickDefault), area) }
        val r = Geometry.toRect(stickDefault, area)
        val fullTravel = 0.5f * r.w * Curves.STICK_TRAVEL_RATIO
        // Inside 0.02 -> 0; at 0.04 (would have been inside old 0.08) -> non-zero!
        engine.onEvent(1, TouchPhase.DOWN, r.cx + fullTravel * 0.015f, r.cy)
        assertEquals(0f, engine.state.lx, 0.0001f)
        engine.onEvent(1, TouchPhase.MOVE, r.cx + fullTravel * 0.04f, r.cy)
        assertTrue(engine.state.lx > 0.01f, "Expected deflection at 4% with 2% default dead zone, got ${engine.state.lx}")
    }

    @Test
    fun stickCompensationZeroAtRestAtLeastCJustPastOneAtFullAndKeepsDirection() {
        val stickL = Control(id = "sl", kind = ControlKind.STICK, side = StickSide.L, a = "LB", x = 25f, y = 30f, w = 40f, h = 40f, dz = 0.02f, curve = 1.0f)
        val stickR = Control(id = "sr", kind = ControlKind.STICK, side = StickSide.R, a = "RB", x = 25f, y = 30f, w = 40f, h = 40f, dz = 0.02f, curve = 1.0f)
        val compL = 0.24f
        val compR = 0.15f
        val engine = TouchEngine().apply { setControls(listOf(stickL, stickR), area, stickCompL = compL, stickCompR = compR) }
        val rL = Geometry.toRect(stickL, area)
        val rR = Geometry.toRect(stickR, area)
        val fullL = 0.5f * rL.w * Curves.STICK_TRAVEL_RATIO
        val fullR = 0.5f * rR.w * Curves.STICK_TRAVEL_RATIO

        // At rest (within dead zone) -> exact 0
        engine.onEvent(1, TouchPhase.DOWN, rL.cx + fullL * 0.01f, rL.cy)
        assertEquals(0f, engine.state.lx)
        assertEquals(0f, engine.state.ly)

        // Just past dead zone at 30 deg angle -> magnitude >= c and direction unchanged
        val angle = Math.toRadians(30.0)
        val ux = cos(angle).toFloat()
        val uy = sin(angle).toFloat() // +y up in output -> -y in screen
        val justPast = fullL * 0.03f
        engine.onEvent(1, TouchPhase.MOVE, rL.cx + ux * justPast, rL.cy - uy * justPast)
        val magJustPast = kotlin.math.hypot(engine.state.lx.toDouble(), engine.state.ly.toDouble()).toFloat()
        assertTrue(magJustPast >= compL, "Expected mag >= $compL just past dead zone, got $magJustPast")
        assertEquals(ux, engine.state.lx / magJustPast, 0.002f)
        assertEquals(uy, engine.state.ly / magJustPast, 0.002f)

        // Full travel -> magnitude == 1 and direction unchanged
        engine.onEvent(1, TouchPhase.MOVE, rL.cx + ux * fullL * 1.5f, rL.cy - uy * fullL * 1.5f)
        val magFull = kotlin.math.hypot(engine.state.lx.toDouble(), engine.state.ly.toDouble()).toFloat()
        assertEquals(1f, magFull, 0.001f)
        assertEquals(ux, engine.state.lx / magFull, 0.002f)
        assertEquals(uy, engine.state.ly / magFull, 0.002f)

        // Right stick uses its own compensation compR independently
        engine.onEvent(2, TouchPhase.DOWN, rR.cx + fullR * 0.03f, rR.cy)
        assertTrue(engine.state.rx >= compR && engine.state.rx < compL, "Expected right stick comp around $compR, got ${engine.state.rx}")
    }
}
