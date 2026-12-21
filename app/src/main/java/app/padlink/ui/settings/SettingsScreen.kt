package app.padlink.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.padlink.R
import app.padlink.data.AppSettings
import app.padlink.data.OrientationMode
import app.padlink.data.TouchHaptics
import app.padlink.link.LinkController
import app.padlink.ui.common.BackArrowIcon
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onOpenTouchTest: () -> Unit,
    onOpenLatencyTest: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val copiedMessage = stringResource(R.string.settings_log_copied)
    val versionName = remember(context) {
        try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    Scaffold(
        containerColor = PadColors.Background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(PadSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(PadSpacing.Sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
            ) {
                val backDesc = stringResource(R.string.action_back)
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(PadSpacing.TouchTargetMin)
                        .semantics { contentDescription = backDesc },
                ) {
                    BackArrowIcon(tint = PadColors.TextPrimary)
                }
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = PadColors.TextPrimary,
                )
            }

            SettingsCard {
                Text(
                    text = stringResource(R.string.settings_touch_haptics),
                    style = MaterialTheme.typography.titleMedium,
                    color = PadColors.TextPrimary,
                )
                ChipGroup(
                    options = listOf(
                        TouchHaptics.OFF to stringResource(R.string.haptics_off),
                        TouchHaptics.LIGHT to stringResource(R.string.haptics_light),
                        TouchHaptics.STRONG to stringResource(R.string.haptics_strong),
                    ),
                    selected = settings.effectiveTouchHaptics(),
                    onSelect = { choice ->
                        onUpdateSettings(
                            settings.copy(
                                hapticsEnabled = choice != TouchHaptics.OFF,
                                touchHaptics = choice,
                            ),
                        )
                    },
                )
            }

            SettingsToggleRow(
                title = stringResource(R.string.settings_game_rumble),
                subtitle = stringResource(R.string.settings_game_rumble_sub),
                checked = settings.gameRumble,
                onCheckedChange = { onUpdateSettings(settings.copy(gameRumble = it)) },
            )

            SettingsCard {
                Text(
                    text = stringResource(R.string.settings_orientation),
                    style = MaterialTheme.typography.titleMedium,
                    color = PadColors.TextPrimary,
                )
                ChipGroup(
                    options = listOf(
                        OrientationMode.AUTO to stringResource(R.string.orientation_auto),
                        OrientationMode.LANDSCAPE to stringResource(R.string.orientation_landscape),
                        OrientationMode.PORTRAIT to stringResource(R.string.orientation_portrait),
                    ),
                    selected = settings.orientation,
                    onSelect = { onUpdateSettings(settings.copy(orientation = it)) },
                )
            }

            SettingsToggleRow(
                title = stringResource(R.string.settings_keep_connected),
                subtitle = stringResource(R.string.settings_keep_connected_sub),
                checked = settings.keepConnectedInBackground,
                onCheckedChange = { onUpdateSettings(settings.copy(keepConnectedInBackground = it)) },
            )

            SettingsActionCard(
                title = stringResource(R.string.settings_touch_test),
                subtitle = stringResource(R.string.settings_touch_test_sub),
                onClick = onOpenTouchTest,
            )

            SettingsActionCard(
                title = stringResource(R.string.settings_latency_test),
                subtitle = stringResource(R.string.settings_latency_test_sub),
                onClick = onOpenLatencyTest,
            )

            AdvancedSettingsSection(
                settings = settings,
                onUpdateSettings = onUpdateSettings,
            )

            SettingsActionCard(
                title = stringResource(R.string.settings_copy_log),
                subtitle = stringResource(R.string.settings_copy_log_sub),
                onClick = {
                    val report = LinkController.formatConnectionLog(context)
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("PadLink connection log", report))
                    scope.launch { snackbarHostState.showSnackbar(copiedMessage) }
                },
            )

            SettingsCard {
                Text(
                    text = stringResource(R.string.settings_about_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = PadColors.TextPrimary,
                )
                if (versionName.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.settings_version_format, versionName),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PadColors.TextSecondary,
                    )
                }
                Text(
                    text = stringResource(R.string.settings_credits_text),
                    style = MaterialTheme.typography.bodySmall,
                    color = PadColors.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun SettingsActionCard(title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(PadSpacing.CardRadius),
        color = PadColors.Surface,
        border = BorderStroke(PadSpacing.BorderWidth, PadColors.Border),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PadSpacing.RowMinHeight)
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PadSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = PadColors.TextSecondary)
        }
    }
}
