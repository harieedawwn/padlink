package app.padlink.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditorEngineTest {

    private fun sampleLayout(): Layout = Layout(
        id = "test",
        name = "Test",
        landscape = listOf(
            Control(id = "a", kind = ControlKind.BUTTON, actions = listOf(Action.A), a = "LT", x = 30f, y = 30f, w = 18f, h = 18f),
            Control(id = "b", kind = ControlKind.BUTTON, actions = listOf(Action.B), a = "RT", x = 30f, y = 30f, w = 18f, h = 18f),
        ),
        portrait = listOf(
            Control(id = "a", kind = ControlKind.BUTTON, actions = listOf(Action.A), a = "LB", x = 24f, y = 40f, w = 18f, h = 18f),
        ),
    )

    @Test
    fun anchorRepickKeepsPositionWithinPointOneU() {
        val areas = listOf(
            PlayArea(0f, 0f, 1600f, 900f),   // 16:9
            PlayArea(0f, 0f, 2100f, 900f),   // 21:9
            PlayArea(0f, 0f, 360f, 640f),    // 360x640 portrait
        )
        for (area in areas) {
            val u = area.u
            val xs = listOf(0.08f, 0.25f, 0.5f, 0.75f, 0.92f)
            val ys = listOf(0.08f, 0.25f, 0.5f, 0.75f, 0.92f)
            for (fx in xs) {
                for (fy in ys) {
                    val cx = area.left + area.width * fx
                    val cy = area.top + area.height * fy
                    val anchored = Geometry.nearestAnchor(cx, cy, area)
                    val ctrl = Control(id = "p", kind = ControlKind.BUTTON, a = anchored.anchor, x = anchored.x, y = anchored.y, w = 18f, h = 18f)
                    val reconstructed = Geometry.toRect(ctrl, area)
                    val errX = abs(reconstructed.cx - cx) / u
                    val errY = abs(reconstructed.cy - cy) / u
                    assertTrue(errX <= 0.1f, "X error $errX > 0.1u for anchor ${anchored.anchor}")
                    assertTrue(errY <= 0.1f, "Y error $errY > 0.1u for anchor ${anchored.anchor}")
                }
            }
        }
    }

    @Test
    fun moveSnapsToCenterEdgeMirrorAndGrid() {
        val area = PlayArea(0f, 0f, 2000f, 1000f) // u = 10px
        val state = EditorState(layout = sampleLayout(), isLandscape = true, selectedId = "a")
        val bRect = Geometry.toRect(state.controls[1], area)

        // Snap to mirror X of control B (mirror of RT x=30 is LT x=30 => cx = 300px)
        val mirrorRes = EditorEngine.moveControlLive(state, "a", 308f, 500f, area, snap = true)
        val aAfterMirror = Geometry.toRect(mirrorRes.controls[0], area)
        assertEquals(300f, aAfterMirror.cx, 0.5f)
        assertTrue(mirrorRes.guides.any { it.isVertical && it.kind == SnapKind.MIRROR })

        // Snap to B's center Y (300px)
        val centerRes = EditorEngine.moveControlLive(state, "a", 500f, bRect.cy + 6f, area, snap = true)
        val aAfterCenter = Geometry.toRect(centerRes.controls[0], area)
        assertEquals(bRect.cy, aAfterCenter.cy, 0.5f)
        assertTrue(centerRes.guides.any { !it.isVertical && it.kind == SnapKind.CENTER })

        // Snap to 2u grid when away from other controls (u = 10px -> 2u = 20px)
        val gridRes = EditorEngine.moveControlLive(state, "a", 613f, 707f, area, snap = true)
        val aAfterGrid = Geometry.toRect(gridRes.controls[0], area)
        assertEquals(620f, aAfterGrid.cx, 0.5f)
        assertEquals(700f, aAfterGrid.cy, 0.5f)
    }

    @Test
    fun resizeHandlesAndSlidersSupport60x10AndClampLimits() {
        val area = PlayArea(0f, 0f, 1600f, 900f) // u = 9px
        val u = area.u
        var state = EditorState(layout = sampleLayout(), isLandscape = true, selectedId = "a")
        val start = state.selectedControl!!
        val startRect = Geometry.toRect(start, area)

        // Resize to 60u wide using RIGHT handle (lockAspect = false)
        state = EditorEngine.resizeControlLive(
            state = state,
            controlId = "a",
            handle = ResizeHandle.RIGHT,
            pointerX = startRect.cx + 30f * u,
            pointerY = startRect.cy,
            area = area,
            lockAspect = false,
            startControl = start,
        )
        assertEquals(60f, state.selectedControl!!.w, 0.5f)
        assertEquals(18f, state.selectedControl!!.h, 0.5f)

        // Resize to 10u high using TOP handle (lockAspect = false)
        val afterW = state.selectedControl!!
        state = EditorEngine.resizeControlLive(
            state = state,
            controlId = "a",
            handle = ResizeHandle.TOP,
            pointerX = startRect.cx,
            pointerY = startRect.cy - 5f * u,
            area = area,
            lockAspect = false,
            startControl = afterW,
        )
        assertEquals(60f, state.selectedControl!!.w, 0.5f)
        assertEquals(10f, state.selectedControl!!.h, 0.5f)

        // Resize to 60u x 10u using sliders
        state = EditorEngine.setControlSizeLive(state, "a", 60f, 10f)
        assertEquals(60f, state.selectedControl!!.w, 0.01f)
        assertEquals(10f, state.selectedControl!!.h, 0.01f)

        // Clamp limits: below 6u and above 100u
        val tooSmall = EditorEngine.setControlSizeLive(state, "a", 2f, 1f)
        assertEquals(LayoutCodec.MIN_CONTROL_SIZE, tooSmall.selectedControl!!.w)
        assertEquals(LayoutCodec.MIN_CONTROL_SIZE, tooSmall.selectedControl!!.h)

        val tooBig = EditorEngine.setControlSizeLive(state, "a", 150f, 200f)
        assertEquals(LayoutCodec.MAX_CONTROL_SIZE, tooBig.selectedControl!!.w)
        assertEquals(LayoutCodec.MAX_CONTROL_SIZE, tooBig.selectedControl!!.h)
    }

    @Test
    fun undoSupports50StepsAndRedoRestores() {
        var state = EditorState(layout = sampleLayout(), isLandscape = true, selectedId = "a")
        // Perform 55 distinct changes; undo stack must cap at 50
        for (i in 1..55) {
            state = EditorEngine.updateSelected(state) { it.copy(w = 10f + (i % 40)) }
        }
        assertEquals(50, state.undoStack.size)
        assertEquals(0, state.redoStack.size)

        var steps = 0
        while (state.canUndo) {
            state = EditorEngine.undo(state)
            steps++
        }
        assertEquals(50, steps)
        assertEquals(50, state.redoStack.size)

        var redoSteps = 0
        while (state.canRedo) {
            state = EditorEngine.redo(state)
            redoSteps++
        }
        assertEquals(50, redoSteps)
    }

    @Test
    fun secondTapOnOverlappingControlsSelectsUnderlyingControl() {
        val area = PlayArea(0f, 0f, 1000f, 1000f)
        val overlapping = Layout(
            id = "ov",
            name = "Overlap",
            landscape = listOf(
                Control(id = "bottom", kind = ControlKind.BUTTON, a = "CC", x = 0f, y = 0f, w = 24f, h = 24f),
                Control(id = "top", kind = ControlKind.BUTTON, a = "CC", x = 0f, y = 0f, w = 24f, h = 24f),
            ),
        )
        var state = EditorState(layout = overlapping, isLandscape = true)
        state = EditorEngine.selectAt(state, area.centerX, area.centerY, area)
        assertEquals("top", state.selectedId)
        state = EditorEngine.selectAt(state, area.centerX, area.centerY, area)
        assertEquals("bottom", state.selectedId)
        // Tapping empty corner clears selection
        state = EditorEngine.selectAt(state, 10f, 10f, area)
        assertNull(state.selectedId)
    }

    @Test
    fun inspectorNeverOverlapsSelectedControlOn360x640InBothOrientations() {
        val portraitArea = PlayArea(0f, 0f, 360f, 640f)
        val landscapeArea = PlayArea(0f, 0f, 640f, 360f)
        val sizes = listOf(12f to 12f, 24f to 16f, 40f to 40f, 60f to 10f, 20f to 70f)
        val fractions = listOf(0.15f, 0.35f, 0.5f, 0.65f, 0.85f)

        for ((isLand, area) in listOf(false to portraitArea, true to landscapeArea)) {
            val preferred = if (isLand) 240f else 220f
            for ((wU, hU) in sizes) {
                for (fx in fractions) {
                    for (fy in fractions) {
                        val cx = area.left + area.width * fx
                        val cy = area.top + area.height * fy
                        val rect = ControlRect(cx, cy, wU * area.u, hU * area.u)
                        val placement = EditorEngine.computeInspectorPlacement(
                            selectedRect = rect,
                            area = area,
                            isLandscape = isLand,
                            preferredExtentPx = preferred,
                            marginPx = 8f,
                        )
                        assertFalse(
                            placement.overlaps(rect),
                            "Inspector $placement overlapped $rect (landscape=$isLand)",
                        )
                    }
                }
            }
        }
    }

    @Test
    fun addAbxyClusterDuplicateDeleteAndConvertOrientation() {
        val area = PlayArea(0f, 0f, 1600f, 900f)
        var state = EditorState(layout = sampleLayout(), isLandscape = true, selectedId = "a")
        state = EditorEngine.addTemplate(state, ControlTemplate.ABXY_CLUSTER, area)
        assertEquals(6, state.controls.size)
        assertNotNull(state.selectedId)

        state = EditorEngine.duplicateSelected(state, area)
        assertEquals(7, state.controls.size)

        state = EditorEngine.deleteSelected(state)
        assertEquals(6, state.controls.size)
        assertNull(state.selectedId)

        val portState = state.copy(isLandscape = false)
        val converted = EditorEngine.convertFromOtherOrientation(portState)
        assertEquals(6, converted.layout.portrait.size)
    }
}
