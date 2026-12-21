package app.padlink.ui.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.padlink.R
import app.padlink.core.Control
import app.padlink.core.Layout
import app.padlink.core.LayoutCodec
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing
import app.padlink.ui.theme.ThemeCatalogSpec
import kotlin.math.roundToInt

/**
 * Compact docked inspector with 3 tabs: Kích thước, Màu, Chức năng.
 * Positioned by [EditorEngine.computeInspectorPlacement] so it never covers the selected control.
 */
@Composable
fun EditorInspector(
    control: Control,
    layout: Layout,
    catalog: ThemeCatalogSpec,
    defaultAccentId: String,
    lockAspect: Boolean,
    onLockAspectChanged: (Boolean) -> Unit,
    onSizeLiveChanged: (Float, Float) -> Unit,
    onSizeCommit: () -> Unit,
    onSizeStep: (Float, Float) -> Unit,
    onControlColorSelected: (String?) -> Unit,
    onApplyColorToAll: (String) -> Unit,
    onOpenCustomColor: (Int) -> Unit,
    onUpdateControl: ((Control) -> Control) -> Unit,
    onUpdateControlLive: ((Control) -> Control) -> Unit,
    onCommitControl: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var tabIndex by remember { mutableIntStateOf(0) }
    val tabs = listOf(
        stringResource(R.string.inspector_tab_size),
        stringResource(R.string.inspector_tab_color),
        stringResource(R.string.inspector_tab_function),
    )

    Surface(
        shape = RoundedCornerShape(PadSpacing.SheetRadius),
        color = PadColors.Surface.copy(alpha = 0.96f),
        border = BorderStroke(PadSpacing.BorderWidth, PadColors.Border),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(PadSpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
            ) {
                tabs.forEachIndexed { index, title ->
                    FilterChip(
                        selected = tabIndex == index,
                        onClick = { tabIndex = index },
                        label = { Text(text = title, style = MaterialTheme.typography.bodySmall, maxLines = 1) },
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
            ) {
                when (tabIndex) {
                    0 -> SizeTab(
                        control = control,
                        lockAspect = lockAspect,
                        onLockAspectChanged = onLockAspectChanged,
                        onSizeLiveChanged = onSizeLiveChanged,
                        onSizeCommit = onSizeCommit,
                        onSizeStep = onSizeStep,
                    )
                    1 -> EditorColorTab(
                        control = control,
                        layout = layout,
                        catalog = catalog,
                        defaultAccentId = defaultAccentId,
                        onControlColorSelected = onControlColorSelected,
                        onApplyColorToAll = onApplyColorToAll,
                        onOpenCustomColor = onOpenCustomColor,
                    )
                    else -> EditorFunctionTab(
                        control = control,
                        labels = layout.labels,
                        onUpdateControl = onUpdateControl,
                        onUpdateControlLive = onUpdateControlLive,
                        onCommitControl = onCommitControl,
                    )
                }
            }
        }
    }
}

@Composable
private fun SizeTab(
    control: Control,
    lockAspect: Boolean,
    onLockAspectChanged: (Boolean) -> Unit,
    onSizeLiveChanged: (Float, Float) -> Unit,
    onSizeCommit: () -> Unit,
    onSizeStep: (Float, Float) -> Unit,
) {
    val ratio = (control.h / control.w.coerceAtLeast(1f)).coerceAtLeast(0.1f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = stringResource(R.string.inspector_lock_aspect), style = MaterialTheme.typography.bodyMedium, color = PadColors.TextPrimary)
        Switch(checked = lockAspect, onCheckedChange = onLockAspectChanged)
    }

    if (lockAspect) {
        SizeSliderRow(
            label = stringResource(R.string.inspector_size),
            value = control.w,
            onLiveChange = { nextW ->
                val nextH = (nextW * ratio).coerceIn(LayoutCodec.MIN_CONTROL_SIZE, LayoutCodec.MAX_CONTROL_SIZE)
                onSizeLiveChanged(nextW, nextH)
            },
            onCommit = onSizeCommit,
            onStep = { delta ->
                val nextW = (control.w + delta).coerceIn(LayoutCodec.MIN_CONTROL_SIZE, LayoutCodec.MAX_CONTROL_SIZE)
                val nextH = (nextW * ratio).coerceIn(LayoutCodec.MIN_CONTROL_SIZE, LayoutCodec.MAX_CONTROL_SIZE)
                onSizeStep(nextW, nextH)
            },
        )
    } else {
        SizeSliderRow(
            label = stringResource(R.string.inspector_width),
            value = control.w,
            onLiveChange = { nextW -> onSizeLiveChanged(nextW, control.h) },
            onCommit = onSizeCommit,
            onStep = { delta ->
                val nextW = (control.w + delta).coerceIn(LayoutCodec.MIN_CONTROL_SIZE, LayoutCodec.MAX_CONTROL_SIZE)
                onSizeStep(nextW, control.h)
            },
        )
        SizeSliderRow(
            label = stringResource(R.string.inspector_height),
            value = control.h,
            onLiveChange = { nextH -> onSizeLiveChanged(control.w, nextH) },
            onCommit = onSizeCommit,
            onStep = { delta ->
                val nextH = (control.h + delta).coerceIn(LayoutCodec.MIN_CONTROL_SIZE, LayoutCodec.MAX_CONTROL_SIZE)
                onSizeStep(control.w, nextH)
            },
        )
    }
}

@Composable
private fun SizeSliderRow(
    label: String,
    value: Float,
    onLiveChange: (Float) -> Unit,
    onCommit: () -> Unit,
    onStep: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = label, style = MaterialTheme.typography.bodySmall, color = PadColors.TextSecondary)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = { onStep(-1f) },
                    contentPadding = PaddingValues(PadSpacing.Xxs),
                    modifier = Modifier
                        .widthIn(min = PadSpacing.TouchTargetMin)
                        .heightIn(min = PadSpacing.TouchTargetMin),
                ) {
                    Text(text = "−", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    text = stringResource(R.string.inspector_unit_format, value.roundToInt()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = PadColors.TextPrimary,
                )
                TextButton(
                    onClick = { onStep(1f) },
                    contentPadding = PaddingValues(PadSpacing.Xxs),
                    modifier = Modifier
                        .widthIn(min = PadSpacing.TouchTargetMin)
                        .heightIn(min = PadSpacing.TouchTargetMin),
                ) {
                    Text(text = "+", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        Slider(
            value = value.coerceIn(LayoutCodec.MIN_CONTROL_SIZE, LayoutCodec.MAX_CONTROL_SIZE),
            onValueChange = { onLiveChange(it.roundToInt().toFloat()) },
            onValueChangeFinished = onCommit,
            valueRange = LayoutCodec.MIN_CONTROL_SIZE..LayoutCodec.MAX_CONTROL_SIZE,
        )
    }
}
