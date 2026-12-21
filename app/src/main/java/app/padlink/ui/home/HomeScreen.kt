package app.padlink.ui.home

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.padlink.R
import app.padlink.core.Layout
import app.padlink.core.LinkStatus
import app.padlink.data.AppSettings
import app.padlink.ui.common.SettingsGearIcon
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing
import app.padlink.ui.theme.ThemeCatalogSpec
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    layouts: List<Layout>,
    storageLoaded: Boolean,
    settings: AppSettings,
    catalog: ThemeCatalogSpec,
    linkStatus: LinkStatus,
    coexWarning: Boolean,
    wifi24Warning: Boolean = false,
    recoveredNotice: Boolean,
    snackbarHostState: SnackbarHostState,
    onDismissCoexWarning: () -> Unit,
    onDismissWifi24Warning: () -> Unit = {},
    onDismissNotice: () -> Unit,
    onOpenConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSelectLayout: (String) -> Unit,
    onEditLayout: (String) -> Unit,
    onRenameLayout: (String, String) -> Unit,
    onDuplicateLayout: (String) -> Unit,
    onShareLayout: (Layout) -> Unit,
    onDeleteLayout: (Layout) -> Pair<Int, Layout>?,
    onRestoreLayout: (Int, Layout) -> Unit,
    onCreateLayout: () -> Unit,
    onImportLayout: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val columns = if (isLandscape) 2 else 1
    val scope = rememberCoroutineScope()
    var renamingLayout by remember { mutableStateOf<Layout?>(null) }

    val deletedTemplate = stringResource(R.string.home_deleted_snackbar)
    val undoLabel = stringResource(R.string.home_undo)

    Scaffold(
        containerColor = PadColors.Background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(innerPadding),
            contentPadding = PaddingValues(PadSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(PadSpacing.Sm),
            horizontalArrangement = Arrangement.spacedBy(PadSpacing.Sm),
        ) {
            item(span = { GridItemSpan(columns) }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineSmall,
                        color = PadColors.TextPrimary,
                    )
                    val settingsDesc = stringResource(R.string.action_settings)
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .size(PadSpacing.TouchTargetMin)
                            .semantics { contentDescription = settingsDesc },
                    ) {
                        SettingsGearIcon(tint = PadColors.TextPrimary)
                    }
                }
            }

            item(span = { GridItemSpan(columns) }) {
                ConnectionRow(
                    status = linkStatus,
                    onConnect = onOpenConnect,
                    onDisconnect = onDisconnect,
                )
            }

            if (coexWarning) {
                item(span = { GridItemSpan(columns) }) {
                    NoticeBanner(
                        message = stringResource(R.string.ble_coex_warning),
                        onDismiss = onDismissCoexWarning,
                    )
                }
            }

            if (wifi24Warning) {
                item(span = { GridItemSpan(columns) }) {
                    NoticeBanner(
                        message = stringResource(R.string.wifi_24ghz_warning),
                        onDismiss = onDismissWifi24Warning,
                    )
                }
            }

            if (recoveredNotice) {
                item(span = { GridItemSpan(columns) }) {
                    NoticeBanner(
                        message = stringResource(R.string.storage_recovered),
                        onDismiss = onDismissNotice,
                    )
                }
            }

            if (!storageLoaded) {
                item(span = { GridItemSpan(columns) }) {
                    Text(
                        text = stringResource(R.string.home_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PadColors.TextSecondary,
                        modifier = Modifier.padding(vertical = PadSpacing.Lg),
                    )
                }
            } else if (layouts.isEmpty()) {
                item(span = { GridItemSpan(columns) }) {
                    Text(
                        text = stringResource(R.string.home_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PadColors.TextSecondary,
                        modifier = Modifier.padding(vertical = PadSpacing.Md),
                    )
                }
            } else {
                items(layouts, key = { it.id }) { layout ->
                    LayoutPreviewCard(
                        layout = layout,
                        catalog = catalog,
                        defaultAccentId = settings.accent,
                        defaultStyle = settings.style,
                        onPlay = { onSelectLayout(layout.id) },
                        onEdit = { onEditLayout(layout.id) },
                        onRename = { renamingLayout = layout },
                        onDuplicate = { onDuplicateLayout(layout.id) },
                        onShare = { onShareLayout(layout) },
                        onDelete = {
                            val removed = onDeleteLayout(layout)
                            if (removed != null) {
                                scope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    val result = snackbarHostState.showSnackbar(
                                        message = String.format(deletedTemplate, removed.second.name),
                                        actionLabel = undoLabel,
                                        duration = SnackbarDuration.Long,
                                    )
                                    if (result == SnackbarResult.ActionPerformed) {
                                        onRestoreLayout(removed.first, removed.second)
                                    }
                                }
                            }
                        },
                    )
                }
            }

            item(span = { GridItemSpan(columns) }) {
                val fontScale = LocalDensity.current.fontScale
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = PadSpacing.Xs),
                ) {
                    val stack = maxWidth < 360.dp || fontScale >= 1.15f
                    if (stack) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
                        ) {
                            OutlinedButton(
                                onClick = onCreateLayout,
                                shape = RoundedCornerShape(PadSpacing.CardRadius),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = PadSpacing.TouchTargetMin),
                            ) {
                                Text(text = stringResource(R.string.home_create_layout), textAlign = TextAlign.Center)
                            }
                            OutlinedButton(
                                onClick = onImportLayout,
                                shape = RoundedCornerShape(PadSpacing.CardRadius),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = PadSpacing.TouchTargetMin),
                            ) {
                                Text(text = stringResource(R.string.home_import_layout), textAlign = TextAlign.Center)
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(PadSpacing.Sm),
                        ) {
                            OutlinedButton(
                                onClick = onCreateLayout,
                                shape = RoundedCornerShape(PadSpacing.CardRadius),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = PadSpacing.TouchTargetMin),
                            ) {
                                Text(text = stringResource(R.string.home_create_layout), textAlign = TextAlign.Center)
                            }
                            OutlinedButton(
                                onClick = onImportLayout,
                                shape = RoundedCornerShape(PadSpacing.CardRadius),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = PadSpacing.TouchTargetMin),
                            ) {
                                Text(text = stringResource(R.string.home_import_layout), textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
    }

    val target = renamingLayout
    if (target != null) {
        RenameLayoutDialog(
            initialName = target.name,
            onDismiss = { renamingLayout = null },
            onConfirm = { newName ->
                onRenameLayout(target.id, newName)
                renamingLayout = null
            },
        )
    }
}
