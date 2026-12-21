package app.padlink.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import app.padlink.R
import app.padlink.core.Action
import app.padlink.core.LabelStyle
import app.padlink.core.Layout
import app.padlink.core.LayoutCodec
import app.padlink.core.LayoutTheme
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadPalette
import app.padlink.ui.theme.PadSpacing
import app.padlink.ui.theme.ThemeCatalog
import app.padlink.ui.theme.ThemeCatalogSpec
import kotlin.math.roundToInt

/**
 * Layout-level settings sheet: name, volume key bindings (+ Android 0.15s note),
 * Xbox/PlayStation labels, floating sticks, button style, per-ABXY colours, accent,
 * opacity, and orientation conversion ("Tạo lại từ chiều kia").
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LayoutSettingsSheet(
    layout: Layout,
    catalog: ThemeCatalogSpec,
    defaultAccentId: String,
    defaultStyle: String,
    onUpdateLayout: ((Layout) -> Layout) -> Unit,
    onUpdateLayoutLive: ((Layout) -> Layout) -> Unit,
    onCommitLayout: () -> Unit,
    onOpenCustomAccent: (Int) -> Unit,
    onConvertFromOtherOrientation: () -> Unit,
    onDismiss: () -> Unit,
) {
    val theme = layout.theme ?: LayoutTheme(accent = defaultAccentId, style = defaultStyle)
    var nameInput by remember(layout.id) { mutableStateOf(layout.name) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = PadColors.Surface,
        shape = RoundedCornerShape(topStart = PadSpacing.SheetRadius, topEnd = PadSpacing.SheetRadius),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PadSpacing.Md)
                .padding(bottom = PadSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(PadSpacing.Sm),
        ) {
            Text(text = stringResource(R.string.layout_settings_title), style = MaterialTheme.typography.titleMedium, color = PadColors.TextPrimary)

            OutlinedTextField(
                value = nameInput,
                onValueChange = { raw ->
                    val limited = raw.take(40)
                    nameInput = limited
                    val trimmed = limited.trim()
                    if (trimmed.isNotEmpty()) onUpdateLayout { it.copy(name = trimmed) }
                },
                singleLine = true,
                label = { Text(stringResource(R.string.home_rename_label)) },
                shape = RoundedCornerShape(PadSpacing.CardRadius),
                modifier = Modifier.fillMaxWidth(),
            )

            VolumeActionPicker(stringResource(R.string.layout_settings_vol_up), layout.volUp, layout.labels) { act ->
                onUpdateLayout { it.copy(volUp = act) }
            }
            VolumeActionPicker(stringResource(R.string.layout_settings_vol_down), layout.volDown, layout.labels) { act ->
                onUpdateLayout { it.copy(volDown = act) }
            }
            Text(text = stringResource(R.string.layout_settings_vol_note), style = MaterialTheme.typography.bodySmall, color = PadColors.TextSecondary)

            Text(text = stringResource(R.string.layout_settings_labels), style = MaterialTheme.typography.bodySmall, color = PadColors.TextSecondary)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs)) {
                FilterChip(
                    selected = layout.labels == LabelStyle.XBOX,
                    onClick = { onUpdateLayout { it.copy(labels = LabelStyle.XBOX) } },
                    label = { Text(stringResource(R.string.labels_xbox)) },
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = layout.labels == LabelStyle.PS,
                    onClick = { onUpdateLayout { it.copy(labels = LabelStyle.PS) } },
                    label = { Text(stringResource(R.string.labels_ps)) },
                    modifier = Modifier.weight(1f),
                )
            }

            SwitchRow(stringResource(R.string.layout_settings_floating_sticks), layout.floatingSticks) { checked ->
                onUpdateLayout { it.copy(floatingSticks = checked) }
            }

            Text(text = stringResource(R.string.layout_settings_game_dz_comp), style = MaterialTheme.typography.bodySmall, color = PadColors.TextSecondary)
            StickCompSlider(
                label = stringResource(R.string.stick_left),
                value = layout.stickCompL,
                onChangeLive = { v -> onUpdateLayoutLive { it.copy(stickCompL = v) } },
                onCommit = onCommitLayout,
            )
            StickCompSlider(
                label = stringResource(R.string.stick_right),
                value = layout.stickCompR,
                onChangeLive = { v -> onUpdateLayoutLive { it.copy(stickCompR = v) } },
                onCommit = onCommitLayout,
            )
            Text(text = stringResource(R.string.layout_settings_game_dz_help), style = MaterialTheme.typography.bodySmall, color = PadColors.TextSecondary)

            Text(text = stringResource(R.string.layout_settings_style), style = MaterialTheme.typography.bodySmall, color = PadColors.TextSecondary)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xxs)) {
                val styles = listOf(
                    "tinted" to stringResource(R.string.style_tinted),
                    "solid" to stringResource(R.string.style_solid),
                    "outline" to stringResource(R.string.style_outline),
                )
                styles.forEach { (id, label) ->
                    FilterChip(
                        selected = theme.style == id,
                        onClick = { onUpdateLayout { it.copy(theme = theme.copy(style = id)) } },
                        label = { Text(label, maxLines = 1) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            SwitchRow(stringResource(R.string.layout_settings_per_abxy), theme.perAbxy) { checked ->
                onUpdateLayout { it.copy(theme = theme.copy(perAbxy = checked)) }
            }

            Text(text = stringResource(R.string.layout_settings_accent), style = MaterialTheme.typography.bodySmall, color = PadColors.TextSecondary)
            AccentSwatchesFlow(
                catalog = catalog,
                selectedAccentIdOrHex = theme.accent,
                onSelectAccentId = { id -> onUpdateLayout { it.copy(theme = theme.copy(accent = id)) } },
                trailing = {
                    OutlinedButton(
                        onClick = {
                            val currentArgb = if (theme.accent.startsWith("#")) {
                                PadPalette.parseHexArgb(theme.accent, PadColors.AccentDefault.toArgb())
                            } else {
                                ThemeCatalog.accentColor(catalog, theme.accent).toArgb()
                            }
                            onOpenCustomAccent(currentArgb)
                        },
                        shape = RoundedCornerShape(PadSpacing.CardRadius),
                        modifier = Modifier.heightIn(min = PadSpacing.TouchTargetMin),
                    ) {
                        Text(stringResource(R.string.inspector_color_custom))
                    }
                },
            )

            Column(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(text = stringResource(R.string.layout_settings_opacity), style = MaterialTheme.typography.bodySmall, color = PadColors.TextSecondary)
                    Text(text = "${(layout.opacity * 100f).roundToInt()}%", style = MaterialTheme.typography.bodySmall, color = PadColors.TextPrimary)
                }
                Slider(
                    value = layout.opacity.coerceIn(LayoutCodec.MIN_OPACITY, LayoutCodec.MAX_OPACITY),
                    onValueChange = { next ->
                        val stepped = (next * 20f).roundToInt() / 20f
                        onUpdateLayoutLive { it.copy(opacity = stepped.coerceIn(LayoutCodec.MIN_OPACITY, LayoutCodec.MAX_OPACITY)) }
                    },
                    onValueChangeFinished = onCommitLayout,
                    valueRange = LayoutCodec.MIN_OPACITY..LayoutCodec.MAX_OPACITY,
                )
            }

            OutlinedButton(
                onClick = {
                    onConvertFromOtherOrientation()
                    onDismiss()
                },
                shape = RoundedCornerShape(PadSpacing.CardRadius),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = PadSpacing.TouchTargetMin),
            ) {
                Text(stringResource(R.string.layout_settings_convert_orientation))
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PadSpacing.TouchTargetMin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyMedium, color = PadColors.TextPrimary, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun StickCompSlider(
    label: String,
    value: Float,
    onChangeLive: (Float) -> Unit,
    onCommit: () -> Unit,
) {
    val clamped = value.coerceIn(0f, Layout.MAX_STICK_COMP)
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(text = label, style = MaterialTheme.typography.bodySmall, color = PadColors.TextPrimary)
            Text(text = "${(clamped * 100f).roundToInt()}%", style = MaterialTheme.typography.bodySmall, color = PadColors.TextPrimary)
        }
        Slider(
            value = clamped,
            onValueChange = { next ->
                val stepped = (next * 100f).roundToInt() / 100f
                onChangeLive(stepped.coerceIn(0f, Layout.MAX_STICK_COMP))
            },
            onValueChangeFinished = onCommit,
            valueRange = 0f..Layout.MAX_STICK_COMP,
        )
    }
}

@Composable
private fun VolumeActionPicker(title: String, selected: Action?, labels: LabelStyle, onSelect: (Action?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val noneText = stringResource(R.string.layout_settings_vol_none)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PadSpacing.TouchTargetMin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyMedium, color = PadColors.TextPrimary, modifier = Modifier.weight(1f))
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                shape = RoundedCornerShape(PadSpacing.CardRadius),
                modifier = Modifier.heightIn(min = PadSpacing.TouchTargetMin),
            ) {
                Text(text = selected?.let { actionChipText(it, labels) } ?: noneText)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, containerColor = PadColors.SurfaceElevated) {
                DropdownMenuItem(text = { Text(noneText, color = PadColors.TextPrimary) }, onClick = { expanded = false; onSelect(null) })
                Action.entries.forEach { act ->
                    DropdownMenuItem(
                        text = { Text(actionChipText(act, labels), color = PadColors.TextPrimary) },
                        onClick = { expanded = false; onSelect(act) },
                    )
                }
            }
        }
    }
}
