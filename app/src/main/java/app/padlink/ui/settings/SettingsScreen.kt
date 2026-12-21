package app.padlink.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.padlink.R
import app.padlink.data.AppSettings
import app.padlink.data.OrientationMode
import app.padlink.data.TouchHaptics
import app.padlink.ui.common.BackArrowIcon
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onOpenTouchTest: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val versionName = remember(context) {
        try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = PadColors.Background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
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
                val currentHaptics = settings.effectiveTouchHaptics()
                ChipGroup(
                    options = listOf(
                        TouchHaptics.OFF to stringResource(R.string.haptics_off),
                        TouchHaptics.LIGHT to stringResource(R.string.haptics_light),
                        TouchHaptics.STRONG to stringResource(R.string.haptics_strong),
                    ),
                    selected = currentHaptics,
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

            Surface(
                shape = RoundedCornerShape(PadSpacing.CardRadius),
                color = PadColors.Surface,
                border = BorderStroke(PadSpacing.BorderWidth, PadColors.Border),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = PadSpacing.RowMinHeight)
                    .clickable(onClick = onOpenTouchTest),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(PadSpacing.Md),
                    verticalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
                ) {
                    Text(
                        text = stringResource(R.string.settings_touch_test),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = stringResource(R.string.settings_touch_test_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = PadColors.TextSecondary,
                    )
                }
            }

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
private fun SettingsCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(PadSpacing.CardRadius),
        color = PadColors.Surface,
        border = BorderStroke(PadSpacing.BorderWidth, PadColors.Border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PadSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(PadSpacing.CardRadius),
        color = PadColors.Surface,
        border = BorderStroke(PadSpacing.BorderWidth, PadColors.Border),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = PadSpacing.RowMinHeight)
                .padding(horizontal = PadSpacing.Md, vertical = PadSpacing.Sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = PadSpacing.Sm),
                verticalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
            ) {
                Text(text = title, style = MaterialTheme.typography.titleMedium, color = PadColors.TextPrimary)
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = PadColors.TextSecondary)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun <T> ChipGroup(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val stack = maxWidth < 340.dp || fontScale >= 1.2f
        if (stack) {
            Column(verticalArrangement = Arrangement.spacedBy(PadSpacing.Xxs)) {
                options.forEach { (value, label) ->
                    FilterChip(
                        selected = value == selected,
                        onClick = { onSelect(value) },
                        label = { Text(text = label) },
                        shape = RoundedCornerShape(PadSpacing.PillRadius),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = PadSpacing.TouchTargetMin),
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
            ) {
                options.forEach { (value, label) ->
                    FilterChip(
                        selected = value == selected,
                        onClick = { onSelect(value) },
                        label = { Text(text = label) },
                        shape = RoundedCornerShape(PadSpacing.PillRadius),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = PadSpacing.TouchTargetMin),
                    )
                }
            }
        }
    }
}
