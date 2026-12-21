package app.padlink.ui.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import app.padlink.R
import app.padlink.core.CapPalette
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadSpacing
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Custom colour picker with hue ring, lightness slider, and hex input.
 */
@Composable
fun ColorPickerDialog(
    initialArgb: Int,
    style: String,
    onDismiss: () -> Unit,
    onConfirmHex: (String) -> Unit,
) {
    val initialHsl = remember(initialArgb) { CapPalette.argbToHsl(initialArgb) }
    var hue by remember(initialArgb) { mutableFloatStateOf(initialHsl.first) }
    var saturation by remember(initialArgb) { mutableFloatStateOf(initialHsl.second.coerceAtLeast(0.65f)) }
    var lightness by remember(initialArgb) { mutableFloatStateOf(initialHsl.third.coerceIn(0.15f, 0.85f)) }
    val currentArgb = CapPalette.hslToArgb(hue, saturation, lightness)
    var hexText by remember(initialArgb) { mutableStateOf(CapPalette.formatHexRgb(currentArgb)) }

    val cap = CapPalette.resolveCap(currentArgb, style)
    val previewFill = if (cap.hasFill) Color(cap.fill) else PadColors.Background
    val previewRim = Color(cap.rim)
    val previewInk = Color(cap.ink)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PadColors.Surface,
        title = {
            Text(
                text = stringResource(R.string.color_picker_title),
                style = MaterialTheme.typography.titleMedium,
                color = PadColors.TextPrimary,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(PadSpacing.Sm),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    HueRing(
                        hueDeg = hue,
                        onHueChange = { nextHue ->
                            hue = nextHue
                            hexText = CapPalette.formatHexRgb(CapPalette.hslToArgb(nextHue, saturation, lightness))
                        },
                    )
                    // Live cap preview inside the hue ring
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(PadSpacing.TouchTargetMin)
                            .background(previewFill, CircleShape)
                            .border(BorderStroke(PadSpacing.BorderWidth * 2, previewRim), CircleShape),
                    ) {
                        Text(
                            text = "A",
                            style = MaterialTheme.typography.titleMedium,
                            color = previewInk,
                        )
                    }
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.color_picker_lightness),
                            style = MaterialTheme.typography.bodySmall,
                            color = PadColors.TextSecondary,
                        )
                        Text(
                            text = "${(lightness * 100f).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = PadColors.TextPrimary,
                        )
                    }
                    Slider(
                        value = lightness,
                        onValueChange = { nextL ->
                            lightness = nextL
                            hexText = CapPalette.formatHexRgb(CapPalette.hslToArgb(hue, saturation, nextL))
                        },
                        valueRange = 0.15f..0.88f,
                    )
                }

                OutlinedTextField(
                    value = hexText,
                    onValueChange = { raw ->
                        hexText = raw.take(7)
                        val clean = raw.trim().removePrefix("#")
                        if (clean.length == 6 && clean.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
                            val parsed = CapPalette.parseHexArgb("#$clean", currentArgb)
                            val hsl = CapPalette.argbToHsl(parsed)
                            hue = hsl.first
                            saturation = hsl.second
                            lightness = hsl.third
                        }
                    },
                    singleLine = true,
                    label = { Text(stringResource(R.string.color_picker_hex)) },
                    shape = RoundedCornerShape(PadSpacing.CardRadius),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirmHex(CapPalette.formatHexRgb(currentArgb)) }) {
                Text(stringResource(R.string.color_picker_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun HueRing(
    hueDeg: Float,
    onHueChange: (Float) -> Unit,
) {
    val sweepColors = remember {
        listOf(
            Color(0xFFFF0000),
            Color(0xFFFFFF00),
            Color(0xFF00FF00),
            Color(0xFF00FFFF),
            Color(0xFF0000FF),
            Color(0xFFFF00FF),
            Color(0xFFFF0000),
        )
    }

    fun updateFromOffset(offset: Offset, width: Float, height: Float) {
        val dx = offset.x - width * 0.5f
        val dy = offset.y - height * 0.5f
        val angle = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()
        onHueChange(((angle % 360f) + 360f) % 360f)
    }

    Canvas(
        modifier = Modifier
            .size(PadSpacing.HueRingSize)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    updateFromOffset(offset, size.width.toFloat(), size.height.toFloat())
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    updateFromOffset(change.position, size.width.toFloat(), size.height.toFloat())
                }
            },
    ) {
        val strokePx = PadSpacing.HueRingStroke.toPx()
        val radius = (size.minDimension - strokePx) * 0.5f
        val center = Offset(size.width * 0.5f, size.height * 0.5f)
        drawCircle(
            brush = Brush.sweepGradient(sweepColors, center = center),
            radius = radius,
            center = center,
            style = Stroke(width = strokePx),
        )
        val rad = hueDeg * (PI / 180.0)
        val thumbCenter = Offset(
            x = center.x + (cos(rad) * radius).toFloat(),
            y = center.y + (sin(rad) * radius).toFloat(),
        )
        drawCircle(color = PadColors.Background, radius = strokePx * 0.48f, center = thumbCenter)
        drawCircle(
            color = PadColors.TextPrimary,
            radius = strokePx * 0.42f,
            center = thumbCenter,
            style = Stroke(width = 3f),
        )
    }
}
