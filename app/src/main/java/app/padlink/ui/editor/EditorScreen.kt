package app.padlink.ui.editor

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import app.padlink.core.EditorEngine
import app.padlink.core.EditorState
import app.padlink.core.Geometry
import app.padlink.core.InspectorDock
import app.padlink.core.Layout
import app.padlink.core.LayoutTheme
import app.padlink.core.PlayArea
import app.padlink.data.AppSettings
import app.padlink.ui.theme.PadSpacing
import app.padlink.ui.theme.ThemeCatalogSpec
import kotlin.math.roundToInt

private enum class ColorPickerTarget {
    NONE,
    SELECTED_CONTROL,
    LAYOUT_ACCENT,
}

@Composable
fun EditorScreen(
    initialLayout: Layout,
    settings: AppSettings,
    catalog: ThemeCatalogSpec,
    onSaveLayout: (Layout) -> Unit,
    onExit: () -> Unit,
) {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var state by remember(initialLayout.id) {
        mutableStateOf(EditorState(layout = initialLayout, isLandscape = isLandscape))
    }

    // Keep editor orientation synced with device orientation (separate landscape & portrait lists)
    LaunchedEffect(isLandscape) {
        if (state.isLandscape != isLandscape) {
            state = state.copy(isLandscape = isLandscape, selectedId = null, guides = emptyList())
        }
    }

    var playArea by remember { mutableStateOf(PlayArea(0f, 0f, 1f, 1f)) }
    var isDragging by remember { mutableStateOf(false) }
    var lockAspect by remember { mutableStateOf(false) }
    var addSheetOpen by remember { mutableStateOf(false) }
    var settingsSheetOpen by remember { mutableStateOf(false) }
    var colorPickerTarget by remember { mutableStateOf(ColorPickerTarget.NONE) }
    var colorPickerInitialArgb by remember { mutableStateOf(0xFFF2B134.toInt()) }
    var sliderBeforeLayout by remember { mutableStateOf<Layout?>(null) }

    fun finishAndSave() {
        onSaveLayout(state.layout)
        onExit()
    }

    BackHandler { finishAndSave() }

    val density = LocalDensity.current
    val selected = state.selectedControl
    val inspectorPlacement = remember(selected, playArea, isLandscape, isDragging) {
        if (selected == null || isDragging || playArea.width <= 1f || playArea.height <= 1f) {
            null
        } else {
            val rect = Geometry.toRect(selected, playArea)
            val preferredPx = with(density) {
                (if (isLandscape) PadSpacing.InspectorLandscapeWidth else PadSpacing.InspectorPortraitHeight).toPx()
            }
            val marginPx = with(density) { PadSpacing.InspectorMargin.toPx() }
            EditorEngine.computeInspectorPlacement(
                selectedRect = rect,
                area = playArea,
                isLandscape = isLandscape,
                preferredExtentPx = preferredPx,
                marginPx = marginPx,
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        EditorCanvas(
            state = state,
            playArea = playArea,
            catalog = catalog,
            defaultAccentId = settings.accent,
            defaultStyle = settings.style,
            lockAspect = lockAspect,
            onAreaChanged = { playArea = it },
            onStateChanged = { state = it },
            onDraggingChanged = { isDragging = it },
            modifier = Modifier.fillMaxSize(),
        )

        // Docked inspector: strictly bounded by placement rect so it never covers the selected control
        if (selected != null && inspectorPlacement != null && inspectorPlacement.width > 1f && inspectorPlacement.height > 1f) {
            val inspW = with(density) { inspectorPlacement.width.toDp() }
            val inspH = with(density) { inspectorPlacement.height.toDp() }
            EditorInspector(
                control = selected,
                layout = state.layout,
                catalog = catalog,
                defaultAccentId = settings.accent,
                lockAspect = lockAspect,
                onLockAspectChanged = { lockAspect = it },
                onSizeLiveChanged = { wU, hU ->
                    if (sliderBeforeLayout == null) sliderBeforeLayout = state.layout
                    state = EditorEngine.setControlSizeLive(state, selected.id, wU, hU)
                },
                onSizeCommit = {
                    val before = sliderBeforeLayout
                    sliderBeforeLayout = null
                    if (before != null) state = EditorEngine.commitGesture(state, before)
                },
                onSizeStep = { wU, hU ->
                    val before = state.layout
                    val next = EditorEngine.setControlSizeLive(state, selected.id, wU, hU)
                    state = EditorEngine.commitGesture(next, before)
                },
                onControlColorSelected = { colorIdOrHex ->
                    state = EditorEngine.updateSelected(state) { it.copy(color = colorIdOrHex) }
                },
                onApplyColorToAll = { accentIdOrHex ->
                    state = EditorEngine.applyAccentToAll(state, accentIdOrHex)
                },
                onOpenCustomColor = { argb ->
                    colorPickerInitialArgb = argb
                    colorPickerTarget = ColorPickerTarget.SELECTED_CONTROL
                },
                onUpdateControl = { transform ->
                    state = EditorEngine.updateSelected(state, transform)
                },
                onUpdateControlLive = { transform ->
                    if (sliderBeforeLayout == null) sliderBeforeLayout = state.layout
                    val id = selected.id
                    val list = state.controls.map { if (it.id == id) transform(it) else it }
                    state = state.copy(layout = EditorEngine.withControls(state.layout, state.isLandscape, list))
                },
                onCommitControl = {
                    val before = sliderBeforeLayout
                    sliderBeforeLayout = null
                    if (before != null) state = EditorEngine.commitGesture(state, before)
                },
                modifier = Modifier
                    .offset { IntOffset(inspectorPlacement.left.roundToInt(), inspectorPlacement.top.roundToInt()) }
                    .width(inspW)
                    .height(inspH)
                    .padding(PadSpacing.Xs),
            )
        }

        // Toolbar collapses while dragging and stays clear of the docked inspector on 360x640 dp
        if (!isDragging) {
            val toolbarAlign = when (inspectorPlacement?.dock) {
                InspectorDock.TOP -> Alignment.BottomCenter
                InspectorDock.RIGHT -> Alignment.TopStart
                InspectorDock.LEFT -> Alignment.TopEnd
                else -> Alignment.TopCenter
            }
            val toolbarMaxWidthMod = if (inspectorPlacement != null &&
                (inspectorPlacement.dock == InspectorDock.LEFT || inspectorPlacement.dock == InspectorDock.RIGHT)
            ) {
                val availDp = with(density) { (playArea.width - inspectorPlacement.width).coerceAtLeast(120f).toDp() }
                Modifier.widthIn(max = availDp)
            } else {
                Modifier
            }
            EditorToolbar(
                canUndo = state.canUndo,
                canRedo = state.canRedo,
                hasSelection = selected != null,
                onDone = ::finishAndSave,
                onUndo = { state = EditorEngine.undo(state) },
                onRedo = { state = EditorEngine.redo(state) },
                onAdd = { addSheetOpen = true },
                onDuplicate = { state = EditorEngine.duplicateSelected(state, playArea) },
                onDelete = { state = EditorEngine.deleteSelected(state) },
                onOpenLayoutSettings = { settingsSheetOpen = true },
                modifier = Modifier
                    .align(toolbarAlign)
                    .then(toolbarMaxWidthMod)
                    .safeDrawingPadding()
                    .padding(PadSpacing.Xs),
            )
        }
    }

    if (addSheetOpen) {
        AddControlSheet(
            layout = state.layout,
            catalog = catalog,
            defaultAccentId = settings.accent,
            defaultStyle = settings.style,
            onSelectTemplate = { template ->
                state = EditorEngine.addTemplate(state, template, playArea)
                addSheetOpen = false
            },
            onDismiss = { addSheetOpen = false },
        )
    }

    if (settingsSheetOpen) {
        LayoutSettingsSheet(
            layout = state.layout,
            catalog = catalog,
            defaultAccentId = settings.accent,
            defaultStyle = settings.style,
            onUpdateLayout = { transform ->
                state = EditorEngine.commitChange(state, transform(state.layout))
            },
            onUpdateLayoutLive = { transform ->
                if (sliderBeforeLayout == null) sliderBeforeLayout = state.layout
                state = state.copy(layout = transform(state.layout))
            },
            onCommitLayout = {
                val before = sliderBeforeLayout
                sliderBeforeLayout = null
                if (before != null) state = EditorEngine.commitGesture(state, before)
            },
            onOpenCustomAccent = { argb ->
                colorPickerInitialArgb = argb
                colorPickerTarget = ColorPickerTarget.LAYOUT_ACCENT
            },
            onConvertFromOtherOrientation = {
                state = EditorEngine.convertFromOtherOrientation(state)
            },
            onDismiss = { settingsSheetOpen = false },
        )
    }

    if (colorPickerTarget != ColorPickerTarget.NONE) {
        val activeStyle = state.layout.theme?.style ?: settings.style
        ColorPickerDialog(
            initialArgb = colorPickerInitialArgb,
            style = activeStyle,
            onDismiss = { colorPickerTarget = ColorPickerTarget.NONE },
            onConfirmHex = { hex ->
                when (colorPickerTarget) {
                    ColorPickerTarget.SELECTED_CONTROL -> {
                        state = EditorEngine.updateSelected(state) { it.copy(color = hex) }
                    }
                    ColorPickerTarget.LAYOUT_ACCENT -> {
                        val currentTheme = state.layout.theme ?: LayoutTheme(accent = settings.accent, style = settings.style)
                        state = EditorEngine.commitChange(
                            state,
                            state.layout.copy(theme = currentTheme.copy(accent = hex)),
                        )
                    }
                    ColorPickerTarget.NONE -> Unit
                }
                colorPickerTarget = ColorPickerTarget.NONE
            },
        )
    }
}
