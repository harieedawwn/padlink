package app.padlink.ui.common

import androidx.compose.ui.graphics.toArgb
import app.padlink.core.Control
import app.padlink.core.ControlKind
import app.padlink.core.ControlRect
import app.padlink.core.ControlShape
import app.padlink.ui.theme.CapColorSet
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadPalette
import app.padlink.ui.theme.PadStrokeTokens
import app.padlink.ui.theme.ThemeCatalog
import app.padlink.ui.theme.ThemeCatalogSpec
import kotlin.math.min

/**
 * Mutable per-control render slot cached by [PadRenderer] to guarantee zero allocations in draw().
 */
internal class PadSlot {
    var control: Control? = null
    var rect: ControlRect = ControlRect(0f, 0f, 0f, 0f)
    var colors: CapColorSet = DEFAULT_CAPS
    var label: String = ""
    var glyph: GlyphKind = GlyphKind.NONE
    var textSizePx: Float = 16f
    var textYOffset: Float = 0f
    var cornerRadius: Float = 0f
    var pressAnim: Float = 0f
    var stickBaseX: Float = 0f
    var stickBaseY: Float = 0f
    var stickOutX: Float = 0f
    var stickOutY: Float = 0f
    var triggerVal: Float = 0f
    var dpadBits: Int = 0
    var toggled: Boolean = false

    companion object {
        val DEFAULT_CAPS = PadPalette.resolveCap(PadColors.AccentDefault.toArgb(), "tinted")
        val CHROME_CAPS = PadPalette.chromeCap()

        fun computeCornerRadius(c: Control, r: ControlRect): Float {
            val short = min(r.w, r.h)
            return when (c.effectiveShape()) {
                ControlShape.CIRCLE -> short * 0.5f
                ControlShape.SQUARE -> short * PadStrokeTokens.SQUARE_CORNER_RATIO
                ControlShape.PILL -> if (r.h > r.w * 1.25f) short * PadStrokeTokens.VERTICAL_PILL_CORNER_RATIO
                else short * PadStrokeTokens.HORIZONTAL_PILL_CORNER_RATIO
            }
        }

        fun resolveAccentArgb(accentIdOrHex: String, catalog: ThemeCatalogSpec): Int =
            if (accentIdOrHex.startsWith("#")) PadPalette.parseHexArgb(accentIdOrHex, PadColors.AccentDefault.toArgb())
            else ThemeCatalog.accentColor(catalog, accentIdOrHex).toArgb()

        fun resolveControlAccent(c: Control, layoutAccent: Int, perAbxy: Boolean, catalog: ThemeCatalogSpec): Int {
            if (!c.color.isNullOrBlank()) return resolveAccentArgb(c.color!!, catalog)
            if (perAbxy && c.kind == ControlKind.BUTTON && c.actions?.size == 1) {
                catalog.abxyColors[c.actions!![0].name]?.let { return PadPalette.parseHexArgb(it, layoutAccent) }
            }
            return layoutAccent
        }
    }
}
