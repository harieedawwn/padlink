package app.padlink.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

private val PadTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = PadTypeSizes.Display,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = PadTypeSizes.Headline,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = PadTypeSizes.Title,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = PadTypeSizes.Body,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = PadTypeSizes.Body,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = PadTypeSizes.Body,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = PadTypeSizes.Caption,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = PadTypeSizes.Caption,
    ),
)

@Composable
fun PadLinkTheme(
    accent: Color = PadColors.AccentDefault,
    content: @Composable () -> Unit,
) {
    val onAccentArgb = PadPalette.ensureContrast(PadColors.OnAccent.toArgb(), accent.toArgb())
    val scheme = darkColorScheme(
        primary = accent,
        onPrimary = Color(onAccentArgb),
        background = PadColors.Background,
        onBackground = PadColors.TextPrimary,
        surface = PadColors.Surface,
        onSurface = PadColors.TextPrimary,
        surfaceVariant = PadColors.SurfaceElevated,
        onSurfaceVariant = PadColors.TextSecondary,
        outline = PadColors.Border,
        error = PadColors.Danger,
    )
    MaterialTheme(
        colorScheme = scheme,
        typography = PadTypography,
        content = content,
    )
}
