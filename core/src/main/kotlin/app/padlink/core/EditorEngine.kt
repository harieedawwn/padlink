package app.padlink.core

import kotlin.math.hypot
import kotlin.math.max

enum class ResizeHandle {
    NONE,
    RIGHT,
    TOP,
    CORNER_TR,
}

data class EditorState(
    val layout: Layout,
    val isLandscape: Boolean,
    val selectedId: String? = null,
    val undoStack: List<Layout> = emptyList(),
    val redoStack: List<Layout> = emptyList(),
    val guides: List<SnapGuide> = emptyList(),
) {
    val controls: List<Control> get() = if (isLandscape) layout.landscape else layout.portrait
    val selectedControl: Control? get() = selectedId?.let { id -> controls.firstOrNull { it.id == id } }
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
}

/**
 * Pure editor logic for PadLink. All state transitions are deterministic and unit-tested in :core.
 */
object EditorEngine {
    const val MAX_UNDO_STEPS = 50

    fun withControls(layout: Layout, isLandscape: Boolean, controls: List<Control>): Layout =
        if (isLandscape) layout.copy(landscape = controls) else layout.copy(portrait = controls)

    fun commitChange(state: EditorState, newLayout: Layout, clearGuides: Boolean = true): EditorState {
        if (newLayout == state.layout) return if (clearGuides) state.copy(guides = emptyList()) else state
        val nextUndo = (state.undoStack + state.layout).takeLast(MAX_UNDO_STEPS)
        val validSelection = state.selectedId?.takeIf { id ->
            val list = if (state.isLandscape) newLayout.landscape else newLayout.portrait
            list.any { it.id == id }
        }
        return state.copy(
            layout = newLayout,
            selectedId = validSelection,
            undoStack = nextUndo,
            redoStack = emptyList(),
            guides = if (clearGuides) emptyList() else state.guides,
        )
    }

    fun commitGesture(state: EditorState, beforeLayout: Layout): EditorState {
        if (beforeLayout == state.layout) return state.copy(guides = emptyList())
        val nextUndo = (state.undoStack + beforeLayout).takeLast(MAX_UNDO_STEPS)
        return state.copy(undoStack = nextUndo, redoStack = emptyList(), guides = emptyList())
    }

    fun undo(state: EditorState): EditorState {
        if (state.undoStack.isEmpty()) return state
        val prev = state.undoStack.last()
        val nextRedo = (state.redoStack + state.layout).takeLast(MAX_UNDO_STEPS)
        val list = if (state.isLandscape) prev.landscape else prev.portrait
        val sel = state.selectedId?.takeIf { id -> list.any { it.id == id } }
        return state.copy(
            layout = prev,
            selectedId = sel,
            undoStack = state.undoStack.dropLast(1),
            redoStack = nextRedo,
            guides = emptyList(),
        )
    }

    fun redo(state: EditorState): EditorState {
        if (state.redoStack.isEmpty()) return state
        val next = state.redoStack.last()
        val nextUndo = (state.undoStack + state.layout).takeLast(MAX_UNDO_STEPS)
        val list = if (state.isLandscape) next.landscape else next.portrait
        val sel = state.selectedId?.takeIf { id -> list.any { it.id == id } }
        return state.copy(
            layout = next,
            selectedId = sel,
            undoStack = nextUndo,
            redoStack = state.redoStack.dropLast(1),
            guides = emptyList(),
        )
    }

    /** Selects a control at (px, py); a second tap on overlapping controls cycles to the one below. */
    fun selectAt(state: EditorState, px: Float, py: Float, area: PlayArea): EditorState {
        val controls = state.controls
        val rects = controls.map { Geometry.toRect(it, area) }
        val hits = mutableListOf<String>()
        for (i in controls.indices.reversed()) {
            if (rects[i].contains(px, py)) hits.add(controls[i].id)
        }
        if (hits.isEmpty()) {
            val maxDist = area.u * 3f
            var nearestId: String? = null
            var nearestDist = maxDist
            for (i in controls.indices.reversed()) {
                val d = rects[i].distanceToEdge(px, py)
                if (d <= nearestDist) {
                    nearestDist = d
                    nearestId = controls[i].id
                }
            }
            return state.copy(selectedId = nearestId, guides = emptyList())
        }
        val currentIdx = state.selectedId?.let { hits.indexOf(it) } ?: -1
        val nextId = if (currentIdx >= 0 && hits.size > 1) hits[(currentIdx + 1) % hits.size] else hits[0]
        return state.copy(selectedId = nextId, guides = emptyList())
    }

    fun hitTestHandle(control: Control, px: Float, py: Float, area: PlayArea, hitRadiusPx: Float): ResizeHandle {
        val r = Geometry.toRect(control, area)
        if (hypot((px - r.right).toDouble(), (py - r.top).toDouble()).toFloat() <= hitRadiusPx) return ResizeHandle.CORNER_TR
        if (hypot((px - r.right).toDouble(), (py - r.cy).toDouble()).toFloat() <= hitRadiusPx) return ResizeHandle.RIGHT
        if (hypot((px - r.cx).toDouble(), (py - r.top).toDouble()).toFloat() <= hitRadiusPx) return ResizeHandle.TOP
        return ResizeHandle.NONE
    }

    fun moveControlLive(
        state: EditorState,
        controlId: String,
        rawCx: Float,
        rawCy: Float,
        area: PlayArea,
        snap: Boolean = true,
    ): EditorState {
        val controls = state.controls
        val idx = controls.indexOfFirst { it.id == controlId }
        if (idx < 0) return state
        val c = controls[idx]
        val rect = Geometry.toRect(c, area)
        val others = controls.filterIndexed { i, _ -> i != idx }.map { Geometry.toRect(it, area) }
        val snapped = if (snap) {
            EditorSnap.snapMove(rawCx, rawCy, rect.w, rect.h, others, area)
        } else {
            SnapResult(rawCx.coerceIn(area.left, area.right), rawCy.coerceIn(area.top, area.bottom), emptyList())
        }
        val anchored = Geometry.nearestAnchor(snapped.cx, snapped.cy, area)
        val nextList = controls.toMutableList().apply { this[idx] = c.copy(a = anchored.anchor, x = anchored.x, y = anchored.y) }
        return state.copy(layout = withControls(state.layout, state.isLandscape, nextList), guides = snapped.guides)
    }

    fun resizeControlLive(
        state: EditorState,
        controlId: String,
        handle: ResizeHandle,
        pointerX: Float,
        pointerY: Float,
        area: PlayArea,
        lockAspect: Boolean,
        startControl: Control,
    ): EditorState {
        if (handle == ResizeHandle.NONE) return state
        val controls = state.controls
        val idx = controls.indexOfFirst { it.id == controlId }
        if (idx < 0) return state
        val u = area.u.coerceAtLeast(0.001f)
        val startRect = Geometry.toRect(startControl, area)
        val ratio = (startControl.h / startControl.w.coerceAtLeast(0.01f)).coerceAtLeast(0.01f)

        var newW = startControl.w
        var newH = startControl.h
        when (handle) {
            ResizeHandle.RIGHT -> {
                newW = EditorSnap.snapSizeU(((pointerX - startRect.cx) * 2f) / u)
                if (lockAspect) newH = EditorSnap.snapSizeU(newW * ratio)
            }
            ResizeHandle.TOP -> {
                newH = EditorSnap.snapSizeU(((startRect.cy - pointerY) * 2f) / u)
                if (lockAspect) newW = EditorSnap.snapSizeU(newH / ratio)
            }
            ResizeHandle.CORNER_TR -> {
                val rawW = ((pointerX - startRect.cx) * 2f) / u
                val rawH = ((startRect.cy - pointerY) * 2f) / u
                if (lockAspect) {
                    val scale = max(rawW / startControl.w.coerceAtLeast(1f), rawH / startControl.h.coerceAtLeast(1f))
                    newW = EditorSnap.snapSizeU(startControl.w * scale)
                    newH = EditorSnap.snapSizeU(startControl.h * scale)
                } else {
                    newW = EditorSnap.snapSizeU(rawW)
                    newH = EditorSnap.snapSizeU(rawH)
                }
            }
            ResizeHandle.NONE -> return state
        }

        val nextList = controls.toMutableList().apply { this[idx] = controls[idx].copy(w = newW, h = newH) }
        return state.copy(layout = withControls(state.layout, state.isLandscape, nextList))
    }

    fun setControlSizeLive(state: EditorState, controlId: String, widthU: Float, heightU: Float): EditorState {
        val controls = state.controls
        val idx = controls.indexOfFirst { it.id == controlId }
        if (idx < 0) return state
        val updated = controls[idx].copy(
            w = widthU.coerceIn(LayoutCodec.MIN_CONTROL_SIZE, LayoutCodec.MAX_CONTROL_SIZE),
            h = heightU.coerceIn(LayoutCodec.MIN_CONTROL_SIZE, LayoutCodec.MAX_CONTROL_SIZE),
        )
        val nextList = controls.toMutableList().apply { this[idx] = updated }
        return state.copy(layout = withControls(state.layout, state.isLandscape, nextList))
    }

    fun updateSelected(state: EditorState, transform: (Control) -> Control): EditorState {
        val id = state.selectedId ?: return state
        val controls = state.controls
        val idx = controls.indexOfFirst { it.id == id }
        if (idx < 0) return state
        val nextList = controls.toMutableList().apply { this[idx] = transform(controls[idx]) }
        return commitChange(state, withControls(state.layout, state.isLandscape, nextList))
    }

    fun addTemplate(state: EditorState, template: ControlTemplate, area: PlayArea): EditorState {
        if (template == ControlTemplate.ABXY_CLUSTER) return addAbxyCluster(state, area)
        val controls = state.controls
        if (controls.size >= LayoutCodec.MAX_CONTROLS_PER_ORIENTATION) return state
        val newId = EditorPlacement.uniqueId(template.baseId, controls)
        val sample = template.createSample(newId)
        val anchored = EditorPlacement.findOpenSpot(controls, sample.w, sample.h, area)
        val placed = sample.copy(a = anchored.anchor, x = anchored.x, y = anchored.y)
        return commitChange(state, withControls(state.layout, state.isLandscape, controls + placed)).copy(selectedId = newId)
    }

    private fun addAbxyCluster(state: EditorState, area: PlayArea): EditorState {
        val controls = state.controls
        val remaining = LayoutCodec.MAX_CONTROLS_PER_ORIENTATION - controls.size
        if (remaining <= 0) return state
        val step = 16.5f
        val size = 18f
        val center = EditorPlacement.findOpenSpot(controls, size * 2.8f, size * 2.8f, area)
        val centerRect = Geometry.toRect(Control("tmp", ControlKind.BUTTON, a = center.anchor, x = center.x, y = center.y, w = size, h = size), area)
        val u = area.u.coerceAtLeast(1f)
        val specs = listOf(
            Triple("a", Action.A, 0f to step),
            Triple("b", Action.B, step to 0f),
            Triple("x", Action.X, -step to 0f),
            Triple("y", Action.Y, 0f to -step),
        ).take(remaining)

        val next = controls.toMutableList()
        var firstId: String? = null
        for ((base, action, offset) in specs) {
            val id = EditorPlacement.uniqueId(base, next)
            if (firstId == null) firstId = id
            val pos = Geometry.nearestAnchor(centerRect.cx + offset.first * u, centerRect.cy + offset.second * u, area)
            next.add(Control(id = id, kind = ControlKind.BUTTON, actions = listOf(action), a = pos.anchor, x = pos.x, y = pos.y, w = size, h = size, shape = ControlShape.CIRCLE))
        }
        return commitChange(state, withControls(state.layout, state.isLandscape, next)).copy(selectedId = firstId)
    }

    fun duplicateSelected(state: EditorState, area: PlayArea): EditorState {
        val controls = state.controls
        if (controls.size >= LayoutCodec.MAX_CONTROLS_PER_ORIENTATION) return state
        val sel = state.selectedControl ?: return state
        val rect = Geometry.toRect(sel, area)
        val u = area.u.coerceAtLeast(1f)
        val newCx = (rect.cx + 6f * u).coerceIn(area.left + rect.w * 0.5f, area.right - rect.w * 0.5f)
        val newCy = (rect.cy + 6f * u).coerceIn(area.top + rect.h * 0.5f, area.bottom - rect.h * 0.5f)
        val pos = Geometry.nearestAnchor(newCx, newCy, area)
        val copyId = EditorPlacement.uniqueId(sel.id, controls)
        val copy = sel.copy(id = copyId, a = pos.anchor, x = pos.x, y = pos.y)
        return commitChange(state, withControls(state.layout, state.isLandscape, controls + copy)).copy(selectedId = copyId)
    }

    fun deleteSelected(state: EditorState): EditorState {
        val id = state.selectedId ?: return state
        val next = state.controls.filterNot { it.id == id }
        if (next.size == state.controls.size) return state
        return commitChange(state, withControls(state.layout, state.isLandscape, next)).copy(selectedId = null)
    }

    fun applyAccentToAll(state: EditorState, accentIdOrHex: String): EditorState {
        val currentTheme = state.layout.theme ?: LayoutTheme()
        val nextLayout = state.layout.copy(
            landscape = state.layout.landscape.map { it.copy(color = null) },
            portrait = state.layout.portrait.map { it.copy(color = null) },
            theme = currentTheme.copy(accent = accentIdOrHex),
        )
        return commitChange(state, nextLayout)
    }

    fun convertFromOtherOrientation(state: EditorState): EditorState {
        val src = if (state.isLandscape) state.layout.portrait else state.layout.landscape
        val converted = EditorPlacement.convertControls(src, targetIsLandscape = state.isLandscape)
        return commitChange(state, withControls(state.layout, state.isLandscape, converted)).copy(selectedId = null)
    }

    fun computeInspectorPlacement(
        selectedRect: ControlRect,
        area: PlayArea,
        isLandscape: Boolean,
        preferredExtentPx: Float,
        marginPx: Float,
    ): InspectorPlacement = EditorPlacement.computeInspectorPlacement(selectedRect, area, isLandscape, preferredExtentPx, marginPx)
}
