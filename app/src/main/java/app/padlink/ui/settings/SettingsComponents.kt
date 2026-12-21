package app.padlink.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.padlink.R
import app.padlink.data.AppSettings
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing

@Composable
internal fun SettingsCard(content: @Composable () -> Unit) {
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
internal fun SettingsToggleRow(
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
internal fun <T> ChipGroup(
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

@Composable
internal fun AdvancedSettingsSection(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(PadSpacing.CardRadius),
        color = PadColors.Surface,
        border = BorderStroke(PadSpacing.BorderWidth, PadColors.Border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = PadSpacing.RowMinHeight)
                    .clickable { expanded = !expanded }
                    .padding(PadSpacing.Md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
                ) {
                    Text(
                        text = stringResource(R.string.settings_advanced_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = PadColors.TextPrimary,
                    )
                    Text(
                        text = stringResource(R.string.settings_advanced_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = PadColors.TextSecondary,
                    )
                }
                Text(
                    text = if (expanded) "▲" else "▼",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PadColors.TextSecondary,
                )
            }
            if (expanded) {
                HorizontalDivider(color = PadColors.Border)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PadSpacing.Md, vertical = PadSpacing.Xs),
                    verticalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
                ) {
                    InlineSwitchRow(
                        title = stringResource(R.string.adv_a4_title),
                        subtitle = stringResource(R.string.adv_a4_sub),
                        checked = settings.advUnbufferedTouch,
                        onCheckedChange = { onUpdateSettings(settings.copy(advUnbufferedTouch = it)) },
                    )
                    InlineSwitchRow(
                        title = stringResource(R.string.adv_b12_title),
                        subtitle = stringResource(R.string.adv_b12_sub),
                        checked = settings.advBleFastDispatch,
                        onCheckedChange = { onUpdateSettings(settings.copy(advBleFastDispatch = it)) },
                    )
                    InlineSwitchRow(
                        title = stringResource(R.string.adv_b3_title),
                        subtitle = stringResource(R.string.adv_b3_sub),
                        checked = settings.advBle2mPhy,
                        onCheckedChange = { onUpdateSettings(settings.copy(advBle2mPhy = it)) },
                    )
                    InlineSwitchRow(
                        title = stringResource(R.string.adv_c1_title),
                        subtitle = stringResource(R.string.adv_c1_sub),
                        checked = settings.advUdpFastKeepAlive,
                        onCheckedChange = { onUpdateSettings(settings.copy(advUdpFastKeepAlive = it)) },
                    )
                    InlineSwitchRow(
                        title = stringResource(R.string.adv_c2_title),
                        subtitle = stringResource(R.string.adv_c2_sub),
                        checked = settings.advWifiBindSocket,
                        onCheckedChange = { onUpdateSettings(settings.copy(advWifiBindSocket = it)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun InlineSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PadSpacing.RowMinHeight)
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = PadSpacing.Xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = PadSpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(PadSpacing.Xxs),
        ) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, color = PadColors.TextPrimary)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = PadColors.TextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
