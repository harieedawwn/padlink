package app.padlink.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.padlink.R
import app.padlink.core.Action
import app.padlink.core.Control
import app.padlink.core.ControlKind
import app.padlink.core.ControlMode
import app.padlink.core.ControlShape
import app.padlink.core.LabelStyle
import app.padlink.core.StickSide
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing
import kotlin.math.roundToInt

/**
 * Function tab inside [EditorInspector]:
 * - Button: multi-action (combo), press mode (hold/toggle/turbo), custom label, shape.
 * - Stick: side (L/R), dead zone, response curve.
 * - Trigger: LT/RT, mode (tap/slide/slideInv), shape.
 * - D-pad: info line.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditorFunctionTab(
    control: Control,
    labels: LabelStyle,
    onUpdateControl: ((Control) -> Control) -> Unit,
    onUpdateControlLive: ((Control) -> Control) -> Unit,
    onCommitControl: () -> Unit,
) {
    when (control.kind) {
        ControlKind.BUTTON -> ButtonFunctionSection(control, labels, onUpdateControl)
        ControlKind.STICK -> StickFunctionSection(control, onUpdateControl, onUpdateControlLive, onCommitControl)
        ControlKind.TRIGGER -> TriggerFunctionSection(control, labels, onUpdateControl)
        ControlKind.DPAD -> {
            Text(
                text = stringResource(R.string.inspector_dpad_info),
                style = MaterialTheme.typography.bodyMedium,
                color = PadColors.TextSecondary,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ButtonFunctionSection(
    control: Control,
    labels: LabelStyle,
    onUpdateControl: ((Control) -> Control) -> Unit,
) {
    val currentActions = control.actions.orEmpty()
    SectionLabel(stringResource(R.string.inspector_actions))
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
        verticalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
    ) {
        Action.entries.forEach { action ->
            val selected = action in currentActions
            FilterChip(
                selected = selected,
                onClick = {
                    val next = if (selected) {
                        if (currentActions.size > 1) currentActions - action else currentActions
                    } else {
                        currentActions + action
                    }
                    onUpdateControl { it.copy(actions = next) }
                },
                label = { Text(actionChipText(action, labels), style = MaterialTheme.typography.bodySmall) },
            )
        }
    }

    SectionLabel(stringResource(R.string.inspector_press_mode))
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
        verticalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
    ) {
        val mode = control.effectiveMode()
        val modes = listOf(
            ControlMode.HOLD to stringResource(R.string.mode_hold),
            ControlMode.TOGGLE to stringResource(R.string.mode_toggle),
            ControlMode.TURBO to stringResource(R.string.mode_turbo),
        )
        modes.forEach { (m, text) ->
            FilterChip(
                selected = mode == m,
                onClick = { onUpdateControl { it.copy(mode = m) } },
                label = { Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 1) },
            )
        }
    }

    OutlinedTextField(
        value = control.label.orEmpty(),
        onValueChange = { raw ->
            val cleaned = raw.take(12).ifBlank { null }
            onUpdateControl { it.copy(label = cleaned) }
        },
        singleLine = true,
        label = { Text(stringResource(R.string.inspector_label)) },
        placeholder = { Text(stringResource(R.string.inspector_label_hint)) },
        shape = RoundedCornerShape(PadSpacing.CardRadius),
        modifier = Modifier.fillMaxWidth(),
    )

    ShapeSelector(control.effectiveShape()) { nextShape ->
        onUpdateControl { it.copy(shape = nextShape) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StickFunctionSection(
    control: Control,
    onUpdateControl: ((Control) -> Control) -> Unit,
    onUpdateControlLive: ((Control) -> Control) -> Unit,
    onCommitControl: () -> Unit,
) {
    SectionLabel(stringResource(R.string.inspector_stick_side))
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
        verticalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
    ) {
        val side = control.side ?: StickSide.L
        FilterChip(
            selected = side == StickSide.L,
            onClick = { onUpdateControl { it.copy(side = StickSide.L) } },
            label = { Text(stringResource(R.string.stick_left), style = MaterialTheme.typography.bodySmall) },
        )
        FilterChip(
            selected = side == StickSide.R,
            onClick = { onUpdateControl { it.copy(side = StickSide.R) } },
            label = { Text(stringResource(R.string.stick_right), style = MaterialTheme.typography.bodySmall) },
        )
    }

    val dz = control.effectiveDeadZone()
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            SectionLabel(stringResource(R.string.inspector_deadzone))
            Text("${(dz * 100f).roundToInt()}%", style = MaterialTheme.typography.bodySmall, color = PadColors.TextPrimary)
        }
        Slider(
            value = dz,
            onValueChange = { next ->
                val rounded = (next * 100f).roundToInt() / 100f
                onUpdateControlLive { it.copy(dz = rounded) }
            },
            onValueChangeFinished = onCommitControl,
            valueRange = 0f..0.4f,
        )
    }

    val curve = control.effectiveCurve()
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            SectionLabel(stringResource(R.string.inspector_curve))
            Text(String.format("%.1f", curve).replace('.', ','), style = MaterialTheme.typography.bodySmall, color = PadColors.TextPrimary)
        }
        Slider(
            value = curve,
            onValueChange = { next ->
                val rounded = (next * 10f).roundToInt() / 10f
                onUpdateControlLive { it.copy(curve = rounded) }
            },
            onValueChangeFinished = onCommitControl,
            valueRange = 0.5f..2.5f,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TriggerFunctionSection(
    control: Control,
    labels: LabelStyle,
    onUpdateControl: ((Control) -> Control) -> Unit,
) {
    val activeAction = control.actions?.firstOrNull() ?: Action.LT
    SectionLabel(stringResource(R.string.inspector_trigger_side))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
    ) {
        listOf(Action.LT, Action.RT).forEach { act ->
            FilterChip(
                selected = activeAction == act,
                onClick = { onUpdateControl { it.copy(actions = listOf(act)) } },
                label = { Text(actionChipText(act, labels), style = MaterialTheme.typography.bodySmall) },
                modifier = Modifier.weight(1f),
            )
        }
    }

    SectionLabel(stringResource(R.string.inspector_trigger_mode))
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
        verticalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
    ) {
        val mode = control.effectiveMode()
        val modes = listOf(
            ControlMode.TAP to stringResource(R.string.trigger_tap),
            ControlMode.SLIDE to stringResource(R.string.trigger_slide),
            ControlMode.SLIDE_INV to stringResource(R.string.trigger_slide_inv),
        )
        modes.forEach { (m, label) ->
            FilterChip(
                selected = mode == m,
                onClick = { onUpdateControl { it.copy(mode = m) } },
                label = { Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 1) },
            )
        }
    }

    ShapeSelector(control.effectiveShape()) { nextShape ->
        onUpdateControl { it.copy(shape = nextShape) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShapeSelector(
    current: ControlShape,
    onSelect: (ControlShape) -> Unit,
) {
    SectionLabel(stringResource(R.string.inspector_shape))
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
        verticalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
    ) {
        val shapes = listOf(
            ControlShape.CIRCLE to stringResource(R.string.shape_circle),
            ControlShape.PILL to stringResource(R.string.shape_pill),
            ControlShape.SQUARE to stringResource(R.string.shape_square),
        )
        shapes.forEach { (shape, text) ->
            FilterChip(
                selected = current == shape,
                onClick = { onSelect(shape) },
                label = { Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 1) },
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = PadColors.TextSecondary,
    )
}

internal fun actionChipText(action: Action, labels: LabelStyle): String = when (action) {
    Action.LB -> if (labels == LabelStyle.PS) "L1" else "LB"
    Action.RB -> if (labels == LabelStyle.PS) "R1" else "RB"
    Action.LT -> if (labels == LabelStyle.PS) "L2" else "LT"
    Action.RT -> if (labels == LabelStyle.PS) "R2" else "RT"
    Action.VIEW -> if (labels == LabelStyle.PS) "Create" else "VIEW"
    Action.MENU -> if (labels == LabelStyle.PS) "Options" else "MENU"
    else -> action.name
}
