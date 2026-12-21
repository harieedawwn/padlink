package app.padlink.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import app.padlink.R
import app.padlink.core.Layout
import app.padlink.ui.common.MoreVertIcon
import app.padlink.ui.common.PadPreview
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing
import app.padlink.ui.theme.ThemeCatalogSpec

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LayoutPreviewCard(
    layout: Layout,
    catalog: ThemeCatalogSpec,
    defaultAccentId: String,
    defaultStyle: String,
    onPlay: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(PadSpacing.CardRadius),
        color = PadColors.Surface,
        border = BorderStroke(PadSpacing.BorderWidth, PadColors.Border),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onPlay,
                onLongClick = { menuExpanded = true },
            ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            PadPreview(
                layout = layout,
                catalog = catalog,
                defaultAccentId = defaultAccentId,
                defaultStyle = defaultStyle,
                isLandscape = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(PadSpacing.PreviewAspectRatio)
                    .padding(PadSpacing.Xs)
                    .clip(RoundedCornerShape(PadSpacing.CardRadius)),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = PadSpacing.Md, end = PadSpacing.Xxs, bottom = PadSpacing.Xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = layout.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = PadColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onEdit,
                    modifier = Modifier.heightIn(min = PadSpacing.TouchTargetMin),
                ) {
                    Text(text = stringResource(R.string.action_edit))
                }
                Box {
                    val moreDesc = stringResource(R.string.home_menu_more)
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier
                            .size(PadSpacing.TouchTargetMin)
                            .semantics { contentDescription = moreDesc },
                    ) {
                        MoreVertIcon(tint = PadColors.TextSecondary)
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = PadColors.SurfaceElevated,
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.home_menu_rename), color = PadColors.TextPrimary) },
                            onClick = {
                                menuExpanded = false
                                onRename()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.home_menu_duplicate), color = PadColors.TextPrimary) },
                            onClick = {
                                menuExpanded = false
                                onDuplicate()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.home_menu_share), color = PadColors.TextPrimary) },
                            onClick = {
                                menuExpanded = false
                                onShare()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.home_menu_delete), color = PadColors.Danger) },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RenameLayoutDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(initialName) { mutableStateOf(initialName) }
    val trimmed = text.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PadColors.Surface,
        title = {
            Text(
                text = stringResource(R.string.home_rename_title),
                style = MaterialTheme.typography.titleMedium,
                color = PadColors.TextPrimary,
            )
        },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text(stringResource(R.string.home_rename_label)) },
                shape = RoundedCornerShape(PadSpacing.CardRadius),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { if (trimmed.isNotEmpty()) onConfirm(trimmed) },
                enabled = trimmed.isNotEmpty(),
            ) {
                Text(stringResource(R.string.home_action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
