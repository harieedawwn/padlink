package app.padlink.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import app.padlink.ui.theme.PadSpacing
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Minimal stroke-based icons drawn on Canvas so the app needs no icon-pack dependency.
 */
@Composable
fun SettingsGearIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = PadSpacing.IconSize,
) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = this.size.minDimension * 0.09f
        val cx = this.size.width * 0.5f
        val cy = this.size.height * 0.5f
        val innerR = this.size.minDimension * 0.17f
        val bodyR = this.size.minDimension * 0.31f
        val toothOut = this.size.minDimension * 0.44f
        drawCircle(color = tint, radius = innerR, center = Offset(cx, cy), style = Stroke(width = stroke))
        drawCircle(color = tint, radius = bodyR, center = Offset(cx, cy), style = Stroke(width = stroke))
        for (i in 0 until 8) {
            val angle = i * (PI / 4.0)
            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            drawLine(
                color = tint,
                start = Offset(cx + cosA * bodyR, cy + sinA * bodyR),
                end = Offset(cx + cosA * toothOut, cy + sinA * toothOut),
                strokeWidth = stroke * 1.15f,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
fun MoreVertIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = PadSpacing.IconSize,
) {
    Canvas(modifier = modifier.size(size)) {
        val cx = this.size.width * 0.5f
        val cy = this.size.height * 0.5f
        val r = this.size.minDimension * 0.085f
        val gap = this.size.minDimension * 0.24f
        drawCircle(color = tint, radius = r, center = Offset(cx, cy - gap))
        drawCircle(color = tint, radius = r, center = Offset(cx, cy))
        drawCircle(color = tint, radius = r, center = Offset(cx, cy + gap))
    }
}

@Composable
fun BackArrowIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = PadSpacing.IconSize,
) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = this.size.minDimension * 0.1f
        val cy = this.size.height * 0.5f
        val left = this.size.width * 0.22f
        val right = this.size.width * 0.78f
        val midX = this.size.width * 0.48f
        val arm = this.size.height * 0.26f
        drawLine(
            color = tint,
            start = Offset(right, cy),
            end = Offset(left, cy),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(left, cy),
            end = Offset(midX, cy - arm),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(left, cy),
            end = Offset(midX, cy + arm),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}
