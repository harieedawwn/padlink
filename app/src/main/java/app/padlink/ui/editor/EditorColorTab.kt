package app.padlink.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import app.padlink.R
import app.padlink.core.Control
import app.padlink.core.Layout
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadPalette
import app.padlink.ui.theme.PadSpacing
import app.padlink.ui.theme.ThemeCatalog
import app.padlink.ui.theme.ThemeCatalogSpec

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccentSwatchesFlow(
    catalog: ThemeCatalogSpec,
    selectedAccentIdOrHex: String?,
    onSelectAccentId: (String) -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
        verticalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
    ) {
        catalog.accents.forEach { spec ->
            val swatchColor = ThemeCatalog.parseHexColor(spec.color)
            val selected = selectedAccentIdOrHex == spec.id ||
                selectedAccentIdOrHex.equals(spec.color, ignoreCase = true)
            Box(
                modifier = Modifier
                    .size(PadSpacing.SwatchSize)
                    .clip(CircleShape)
                    .background(swatchColor)
                    .border(
                        width = if (selected) PadSpacing.Xxs else PadSpacing.BorderWidth,
                        color = if (selected) PadColors.TextPrimary else PadColors.Border,
                        shape = CircleShape,
                    )
                    .clickable { onSelectAccentId(spec.id) },
            )
        }
        trailing?.invoke()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditorColorTab(
    control: Control,
    layout: Layout,
    catalog: ThemeCatalogSpec,
    defaultAccentId: String,
    onControlColorSelected: (String?) -> Unit,
    onApplyColorToAll: (String) -> Unit,
    onOpenCustomColor: (Int) -> Unit,
) {
    val activeAccentId = control.color ?: layout.theme?.accent ?: defaultAccentId
    val activeArgb = if (activeAccentId.startsWith("#")) {
        PadPalette.parseHexArgb(activeAccentId, PadColors.AccentDefault.toArgb())
    } else {
        ThemeCatalog.accentColor(catalog, activeAccentId).toArgb()
    }

    AccentSwatchesFlow(
        catalog = catalog,
        selectedAccentIdOrHex = control.color,
        onSelectAccentId = { onControlColorSelected(it) },
    )

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
        verticalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
    ) {
        OutlinedButton(
            onClick = { onControlColorSelected(null) },
            shape = RoundedCornerShape(PadSpacing.CardRadius),
            contentPadding = PaddingValues(horizontal = PadSpacing.Sm, vertical = PadSpacing.Xs),
            modifier = Modifier.heightIn(min = PadSpacing.TouchTargetMin),
        ) {
            Text(text = stringResource(R.string.inspector_color_default), maxLines = 1)
        }
        OutlinedButton(
            onClick = { onOpenCustomColor(activeArgb) },
            shape = RoundedCornerShape(PadSpacing.CardRadius),
            contentPadding = PaddingValues(horizontal = PadSpacing.Sm, vertical = PadSpacing.Xs),
            modifier = Modifier.heightIn(min = PadSpacing.TouchTargetMin),
        ) {
            Text(text = stringResource(R.string.inspector_color_custom), maxLines = 1)
        }
    }

    OutlinedButton(
        onClick = { onApplyColorToAll(activeAccentId) },
        shape = RoundedCornerShape(PadSpacing.CardRadius),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PadSpacing.TouchTargetMin),
    ) {
        Text(text = stringResource(R.string.inspector_apply_all))
    }
}
