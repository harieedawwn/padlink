package app.padlink.ui.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.padlink.R
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing

/**
 * Compact floating editor toolbar. Collapses while dragging a control.
 */
@Composable
fun EditorToolbar(
    canUndo: Boolean,
    canRedo: Boolean,
    hasSelection: Boolean,
    onDone: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onAdd: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onOpenLayoutSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(PadSpacing.CardRadius),
        color = PadColors.Surface.copy(alpha = 0.94f),
        border = BorderStroke(PadSpacing.BorderWidth, PadColors.Border),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = PadSpacing.Xs, vertical = PadSpacing.Xxs),
            horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onDone,
                shape = RoundedCornerShape(PadSpacing.CardRadius),
                modifier = Modifier.heightIn(min = PadSpacing.TouchTargetMin),
            ) {
                Text(text = stringResource(R.string.editor_done))
            }
            ToolbarTextAction(
                label = stringResource(R.string.editor_undo),
                enabled = canUndo,
                onClick = onUndo,
            )
            ToolbarTextAction(
                label = stringResource(R.string.editor_redo),
                enabled = canRedo,
                onClick = onRedo,
            )
            ToolbarTextAction(
                label = stringResource(R.string.editor_add),
                enabled = true,
                onClick = onAdd,
            )
            if (hasSelection) {
                ToolbarTextAction(
                    label = stringResource(R.string.editor_duplicate),
                    enabled = true,
                    onClick = onDuplicate,
                )
                TextButton(
                    onClick = onDelete,
                    modifier = Modifier.heightIn(min = PadSpacing.TouchTargetMin),
                ) {
                    Text(
                        text = stringResource(R.string.editor_delete),
                        color = PadColors.Danger,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            ToolbarTextAction(
                label = stringResource(R.string.editor_layout_settings),
                enabled = true,
                onClick = onOpenLayoutSettings,
            )
        }
    }
}

@Composable
private fun ToolbarTextAction(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.heightIn(min = PadSpacing.TouchTargetMin),
    ) {
        Text(
            text = label,
            color = if (enabled) PadColors.TextPrimary else PadColors.TextSecondary.copy(alpha = 0.45f),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}
