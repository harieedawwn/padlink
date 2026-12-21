package app.padlink.ui.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import app.padlink.R
import app.padlink.core.Action
import app.padlink.core.Control
import app.padlink.core.ControlKind
import app.padlink.core.ControlShape
import app.padlink.core.ControlTemplate
import app.padlink.core.Layout
import app.padlink.core.PlayArea
import app.padlink.ui.common.PadRenderer
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing
import app.padlink.ui.theme.ThemeCatalogSpec

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddControlSheet(
    layout: Layout,
    catalog: ThemeCatalogSpec,
    defaultAccentId: String,
    defaultStyle: String,
    onSelectTemplate: (ControlTemplate) -> Unit,
    onDismiss: () -> Unit,
) {
    val templates = remember { ControlTemplate.entries }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = PadColors.Surface,
        shape = RoundedCornerShape(topStart = PadSpacing.SheetRadius, topEnd = PadSpacing.SheetRadius),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PadSpacing.Md)
                .padding(bottom = PadSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(PadSpacing.Sm),
        ) {
            Text(
                text = stringResource(R.string.add_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                color = PadColors.TextPrimary,
            )
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = PadSpacing.TemplateTileMinWidth),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = PadSpacing.AddGridMaxHeight),
                contentPadding = PaddingValues(vertical = PadSpacing.Xs),
                horizontalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
                verticalArrangement = Arrangement.spacedBy(PadSpacing.Xs),
            ) {
                items(templates, key = { it.name }) { template ->
                    TemplateTile(
                        template = template,
                        layout = layout,
                        catalog = catalog,
                        defaultAccentId = defaultAccentId,
                        defaultStyle = defaultStyle,
                        onClick = { onSelectTemplate(template) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TemplateTile(
    template: ControlTemplate,
    layout: Layout,
    catalog: ThemeCatalogSpec,
    defaultAccentId: String,
    defaultStyle: String,
    onClick: () -> Unit,
) {
    val previewControls = remember(template) { previewControlsFor(template) }
    val renderer = remember { PadRenderer().apply { showChrome = false } }

    Surface(
        shape = RoundedCornerShape(PadSpacing.CardRadius),
        color = PadColors.SurfaceElevated,
        border = BorderStroke(PadSpacing.BorderWidth, PadColors.Border),
        modifier = Modifier
            .fillMaxWidth()
            .height(PadSpacing.TemplateTileHeight)
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PadSpacing.Xs),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                if (size.width <= 0f || size.height <= 0f) return@Canvas
                val area = PlayArea(0f, 0f, size.width, size.height)
                renderer.configure(
                    layout = layout,
                    controls = previewControls,
                    area = area,
                    isLandscape = true,
                    catalog = catalog,
                    defaultAccentId = defaultAccentId,
                    defaultStyle = defaultStyle,
                )
                drawIntoCanvas { canvas -> renderer.draw(canvas.nativeCanvas) }
            }
            Text(
                text = templateLabel(template),
                style = MaterialTheme.typography.bodySmall,
                color = PadColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun previewControlsFor(template: ControlTemplate): List<Control> {
    if (template == ControlTemplate.ABXY_CLUSTER) {
        return listOf(
            Control("y", ControlKind.BUTTON, listOf(Action.Y), a = "CC", x = 0f, y = -28f, w = 32f, h = 32f, shape = ControlShape.CIRCLE),
            Control("a", ControlKind.BUTTON, listOf(Action.A), a = "CC", x = 0f, y = 28f, w = 32f, h = 32f, shape = ControlShape.CIRCLE),
            Control("x", ControlKind.BUTTON, listOf(Action.X), a = "CC", x = -28f, y = 0f, w = 32f, h = 32f, shape = ControlShape.CIRCLE),
            Control("b", ControlKind.BUTTON, listOf(Action.B), a = "CC", x = 28f, y = 0f, w = 32f, h = 32f, shape = ControlShape.CIRCLE),
        )
    }
    val sample = template.createSample()
    val scale = 78f / maxOf(sample.w, sample.h).coerceAtLeast(1f)
    return listOf(sample.copy(a = "CC", x = 0f, y = 0f, w = (sample.w * scale).coerceAtMost(90f), h = (sample.h * scale).coerceAtMost(84f)))
}

@Composable
private fun templateLabel(template: ControlTemplate): String = when (template) {
    ControlTemplate.STICK_L -> stringResource(R.string.tpl_stick_l)
    ControlTemplate.STICK_R -> stringResource(R.string.tpl_stick_r)
    ControlTemplate.DPAD -> stringResource(R.string.tpl_dpad)
    ControlTemplate.ABXY_CLUSTER -> stringResource(R.string.tpl_abxy)
    ControlTemplate.BTN_A -> "A"
    ControlTemplate.BTN_B -> "B"
    ControlTemplate.BTN_X -> "X"
    ControlTemplate.BTN_Y -> "Y"
    ControlTemplate.BTN_LB -> "LB"
    ControlTemplate.BTN_RB -> "RB"
    ControlTemplate.LT_TAP -> stringResource(R.string.tpl_lt_tap)
    ControlTemplate.RT_TAP -> stringResource(R.string.tpl_rt_tap)
    ControlTemplate.LT_SLIDE -> stringResource(R.string.tpl_lt_slide)
    ControlTemplate.RT_SLIDE -> stringResource(R.string.tpl_rt_slide)
    ControlTemplate.BTN_VIEW -> stringResource(R.string.tpl_view)
    ControlTemplate.BTN_MENU -> stringResource(R.string.tpl_menu)
    ControlTemplate.BTN_GUIDE -> stringResource(R.string.tpl_guide)
    ControlTemplate.BTN_L3 -> "L3"
    ControlTemplate.BTN_R3 -> "R3"
    ControlTemplate.BTN_COMBO -> stringResource(R.string.tpl_combo)
}
