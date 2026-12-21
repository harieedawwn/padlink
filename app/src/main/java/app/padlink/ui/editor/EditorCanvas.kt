package app.padlink.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import app.padlink.core.Control
import app.padlink.core.EditorEngine
import app.padlink.core.EditorState
import app.padlink.core.Geometry
import app.padlink.core.Layout
import app.padlink.core.PlayArea
import app.padlink.core.ResizeHandle
import app.padlink.ui.common.PadRenderer
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing
import app.padlink.ui.theme.ThemeCatalogSpec
import kotlin.math.hypot

/**
 * Direct-manipulation editor canvas backed by the same [PadRenderer] as Play.
 * Supports tap selection (with overlap cycling), direct drag with snapping guides,
 * and three resize handles (right = width, top = height, top-right corner = both).
 */
@Composable
fun EditorCanvas(
    state: EditorState,
    playArea: PlayArea,
    catalog: ThemeCatalogSpec,
    defaultAccentId: String,
    defaultStyle: String,
    lockAspect: Boolean,
    onAreaChanged: (PlayArea) -> Unit,
    onStateChanged: (EditorState) -> Unit,
    onDraggingChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val renderer = remember { PadRenderer() }
    val density = LocalDensity.current
    val layoutDir = LocalLayoutDirection.current
    val cutout = WindowInsets.displayCutout
    val cutLeft = cutout.getLeft(density, layoutDir).toFloat()
    val cutRight = cutout.getRight(density, layoutDir).toFloat()
    val cutTop = cutout.getTop(density).toFloat()
    val cutBottom = cutout.getBottom(density).toFloat()
    val handleRadiusPx = with(density) { PadSpacing.HandleRadiusDp.toPx() }
    val handleHitPx = with(density) { PadSpacing.HandleHitRadiusDp.toPx() }
    val accentColor = MaterialTheme.colorScheme.primary
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f) }

    val latestState by rememberUpdatedState(state)
    val latestArea by rememberUpdatedState(playArea)
    val latestLockAspect by rememberUpdatedState(lockAspect)

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { sz ->
                if (sz.width > 0 && sz.height > 0) {
                    val isLand = sz.width >= sz.height
                    val top = if (isLand) 0f else cutTop
                    val bottom = if (isLand) 0f else cutBottom
                    onAreaChanged(
                        PlayArea(
                            left = cutLeft,
                            top = top,
                            width = (sz.width - cutLeft - cutRight).coerceAtLeast(1f),
                            height = (sz.height - top - bottom).coerceAtLeast(1f),
                        ),
                    )
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val area = latestArea
                    if (area.width <= 1f || area.height <= 1f) return@awaitEachGesture

                    val startPos = down.position
                    val current = latestState
                    val selected = current.selectedControl
                    val activeHandle = if (selected != null) {
                        EditorEngine.hitTestHandle(selected, startPos.x, startPos.y, area, handleHitPx)
                    } else {
                        ResizeHandle.NONE
                    }

                    // Determine if we're dragging a handle, dragging a control, or tapping.
                    var dragControlId: String? = null
                    var dragOffsetX = 0f
                    var dragOffsetY = 0f
                    var beforeLayout: Layout = current.layout
                    var startControl: Control? = selected

                    if (activeHandle != ResizeHandle.NONE && selected != null) {
                        dragControlId = selected.id
                    } else {
                        // Check if finger went down on selected control or another control
                        val hitCtrl = if (selected != null && Geometry.toRect(selected, area).contains(startPos.x, startPos.y)) {
                            selected
                        } else {
                            current.controls.lastOrNull { Geometry.toRect(it, area).contains(startPos.x, startPos.y) }
                        }
                        if (hitCtrl != null) {
                            dragControlId = hitCtrl.id
                            startControl = hitCtrl
                            val r = Geometry.toRect(hitCtrl, area)
                            dragOffsetX = r.cx - startPos.x
                            dragOffsetY = r.cy - startPos.y
                        }
                    }

                    var moved = false
                    val dragSlop = viewConfiguration.touchSlop
                    var workingState = current

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (moved) {
                                onDraggingChanged(false)
                                onStateChanged(EditorEngine.commitGesture(workingState, beforeLayout))
                            } else if (activeHandle == ResizeHandle.NONE) {
                                onStateChanged(EditorEngine.selectAt(latestState, startPos.x, startPos.y, area))
                            }
                            break
                        }

                        val pos = change.position
                        val dist = hypot((pos.x - startPos.x).toDouble(), (pos.y - startPos.y).toDouble()).toFloat()
                        if (!moved && dist > dragSlop && dragControlId != null) {
                            moved = true
                            beforeLayout = workingState.layout
                            if (workingState.selectedId != dragControlId) {
                                workingState = workingState.copy(selectedId = dragControlId)
                            }
                            onDraggingChanged(true)
                        }

                        if (moved && dragControlId != null) {
                            change.consume()
                            workingState = if (activeHandle != ResizeHandle.NONE && startControl != null) {
                                EditorEngine.resizeControlLive(
                                    state = workingState,
                                    controlId = dragControlId,
                                    handle = activeHandle,
                                    pointerX = pos.x,
                                    pointerY = pos.y,
                                    area = area,
                                    lockAspect = latestLockAspect,
                                    startControl = startControl,
                                )
                            } else {
                                EditorEngine.moveControlLive(
                                    state = workingState,
                                    controlId = dragControlId,
                                    rawCx = pos.x + dragOffsetX,
                                    rawCy = pos.y + dragOffsetY,
                                    area = area,
                                    snap = true,
                                )
                            }
                            onStateChanged(workingState)
                        }
                    }
                }
            },
    ) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val isLand = size.width >= size.height
        val top = if (isLand) 0f else cutTop
        val bottom = if (isLand) 0f else cutBottom
        val area = PlayArea(
            left = cutLeft,
            top = top,
            width = (size.width - cutLeft - cutRight).coerceAtLeast(1f),
            height = (size.height - top - bottom).coerceAtLeast(1f),
        )
        renderer.showChrome = true
        renderer.configure(
            layout = state.layout,
            controls = state.controls,
            area = area,
            isLandscape = state.isLandscape,
            catalog = catalog,
            defaultAccentId = defaultAccentId,
            defaultStyle = defaultStyle,
        )
        drawIntoCanvas { canvas ->
            renderer.draw(canvas.nativeCanvas)
        }

        // Draw snap guide lines
        for (guide in state.guides) {
            if (guide.isVertical) {
                drawLine(
                    color = accentColor.copy(alpha = 0.7f),
                    start = Offset(guide.positionPx, area.top),
                    end = Offset(guide.positionPx, area.bottom),
                    strokeWidth = 2f,
                    pathEffect = dashEffect,
                )
            } else {
                drawLine(
                    color = accentColor.copy(alpha = 0.7f),
                    start = Offset(area.left, guide.positionPx),
                    end = Offset(area.right, guide.positionPx),
                    strokeWidth = 2f,
                    pathEffect = dashEffect,
                )
            }
        }

        // Draw selection bounds & 3 resize handles (Right = width, Top = height, Corner TR = both)
        val sel = state.selectedControl
        if (sel != null) {
            val r = Geometry.toRect(sel, area)
            drawRoundRect(
                color = accentColor,
                topLeft = Offset(r.left, r.top),
                size = Size(r.w, r.h),
                cornerRadius = CornerRadius(6f, 6f),
                style = Stroke(width = 3f, pathEffect = dashEffect),
            )
            val handles = listOf(
                Offset(r.right, r.cy),   // Width handle
                Offset(r.cx, r.top),     // Height handle
                Offset(r.right, r.top),  // Corner handle (both)
            )
            for (h in handles) {
                drawCircle(color = PadColors.Background, radius = handleRadiusPx + 2f, center = h)
                drawCircle(color = accentColor, radius = handleRadiusPx, center = h)
                drawCircle(color = PadColors.TextPrimary, radius = handleRadiusPx * 0.42f, center = h)
            }
        }
    }
}
