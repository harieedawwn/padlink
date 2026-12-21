package app.padlink.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object PadColors {
    val Background = Color(0xFF000000)
    val Surface = Color(0xFF141416)
    val SurfaceElevated = Color(0xFF1E1E21)
    val Border = Color(0xFF2D2D33)
    val TextPrimary = Color(0xFFF3F1EC)
    val TextSecondary = Color(0xFFA9A6A0)
    val AccentDefault = Color(0xFFF2B134)
    val OnAccent = Color(0xFF12100C)
    val Danger = Color(0xFFF0525A)
    val Success = Color(0xFF8CCB5E)
    val WarningBg = Color(0xFF241D12)

    // Pad surface & chrome tokens (ARGB Ints for Canvas renderer)
    const val PAD_BG_INT = 0xFF000000.toInt()
    const val PAD_TINT_BASE_INT = 0xFF0B0B0C.toInt()
    const val CHROME_FILL_INT = 0xFF1B1B1E.toInt()
    const val CHROME_RIM_INT = 0xFF3A3A40.toInt()
    const val CHROME_INK_INT = 0xFF9A9AA0.toInt()
    const val BLACK_INT = 0xFF000000.toInt()
    const val WHITE_INT = 0xFFFFFFFF.toInt()
}

object PadSpacing {
    val Xxs = 4.dp
    val Xs = 8.dp
    val Sm = 12.dp
    val Md = 16.dp
    val Lg = 24.dp
    val Xl = 32.dp

    val SheetRadius = 20.dp
    val CardRadius = 14.dp
    val PillRadius = 999.dp
    val BorderWidth = 1.dp
    val RowMinHeight = 56.dp
    val TouchTargetMin = 48.dp
    val PreviewAspectRatio = 1.9f
    val PanelMaxWidth = 360.dp
    val StatusDotSize = 8.dp
    val IconSize = 22.dp
    val SwatchSize = 36.dp
    val InspectorLandscapeWidth = 248.dp
    val InspectorPortraitHeight = 236.dp
    val InspectorMargin = 8.dp
    val HandleRadiusDp = 9.dp
    val HandleHitRadiusDp = 24.dp
    val HueRingSize = 184.dp
    val HueRingStroke = 22.dp
    val TemplateTileHeight = 92.dp
    val TemplateTileMinWidth = 96.dp
    val AddGridMaxHeight = 380.dp
}

object PadTypeSizes {
    val Caption = 13.sp
    val Body = 15.sp
    val Title = 17.sp
    val Headline = 22.sp
    val Display = 28.sp
}

object PadStrokeTokens {
    const val RIM_RATIO_U = 0.52f
    const val OUTLINE_RIM_RATIO_U = 0.72f
    const val GLYPH_STROKE_RATIO = 0.085f
    const val MIN_STROKE_PX = 1.5f
    const val SQUARE_CORNER_RATIO = 0.22f
    const val VERTICAL_PILL_CORNER_RATIO = 0.36f
    const val HORIZONTAL_PILL_CORNER_RATIO = 0.50f
    const val STICK_KNOB_RATIO = 0.48f
    const val DPAD_CHEVRON_OFFSET_RATIO = 0.58f
    const val DPAD_CHEVRON_SIZE_RATIO = 0.16f
    const val PRESSED_SCALE = 0.94f
    const val PRESSED_BRIGHTEN = 0.18f
    const val PRESS_IN_MS = 40f
    const val PRESS_OUT_MS = 90f
}
