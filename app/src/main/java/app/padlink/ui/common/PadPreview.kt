package app.padlink.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import app.padlink.core.Layout
import app.padlink.core.PlayArea
import app.padlink.ui.theme.ThemeCatalogSpec

/**
 * Live preview composable for Home and Editor thumbnails, backed by the same [PadRenderer].
 */
@Composable
fun PadPreview(
    layout: Layout,
    catalog: ThemeCatalogSpec,
    defaultAccentId: String,
    defaultStyle: String,
    modifier: Modifier = Modifier,
    isLandscape: Boolean = true,
) {
    val renderer = remember { PadRenderer() }
    val controls = if (isLandscape) layout.landscape else layout.portrait

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val padX = w * 0.02f
        val padY = h * 0.03f
        val area = PlayArea(padX, padY, (w - padX * 2f).coerceAtLeast(1f), (h - padY * 2f).coerceAtLeast(1f))
        renderer.configure(
            layout = layout,
            controls = controls,
            area = area,
            isLandscape = isLandscape,
            catalog = catalog,
            defaultAccentId = defaultAccentId,
            defaultStyle = defaultStyle,
        )
        drawIntoCanvas { canvas ->
            renderer.draw(canvas.nativeCanvas)
        }
    }
}
