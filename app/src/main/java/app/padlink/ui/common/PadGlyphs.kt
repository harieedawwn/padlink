package app.padlink.ui.common

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import app.padlink.core.Action
import app.padlink.core.Btn
import app.padlink.core.Control
import app.padlink.core.ControlKind
import app.padlink.core.LabelStyle
import app.padlink.ui.theme.PadStrokeTokens
import kotlin.math.max

enum class GlyphKind {
    NONE,
    PS_CROSS,
    PS_CIRCLE,
    PS_SQUARE,
    PS_TRIANGLE,
    ICON_VIEW,
    ICON_GUIDE,
    ICON_MENU,
    ICON_CHROME,
}

/**
 * Allocation-free vector glyph drawer and label/glyph resolver for PadRenderer.
 */
class PadGlyphs {
    private val path = Path()
    private val rect = RectF()
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    fun resolveGlyph(c: Control, labels: LabelStyle): GlyphKind {
        if (!c.label.isNullOrBlank()) return GlyphKind.NONE
        val acts = c.actions
        if (c.kind != ControlKind.BUTTON || acts == null || acts.size != 1) return GlyphKind.NONE
        return when (acts[0]) {
            Action.VIEW -> GlyphKind.ICON_VIEW
            Action.GUIDE -> GlyphKind.ICON_GUIDE
            Action.MENU -> GlyphKind.ICON_MENU
            Action.A -> if (labels == LabelStyle.PS) GlyphKind.PS_CROSS else GlyphKind.NONE
            Action.B -> if (labels == LabelStyle.PS) GlyphKind.PS_CIRCLE else GlyphKind.NONE
            Action.X -> if (labels == LabelStyle.PS) GlyphKind.PS_SQUARE else GlyphKind.NONE
            Action.Y -> if (labels == LabelStyle.PS) GlyphKind.PS_TRIANGLE else GlyphKind.NONE
            else -> GlyphKind.NONE
        }
    }

    fun resolveLabel(c: Control, labels: LabelStyle): String {
        if (!c.label.isNullOrBlank()) return c.label!!
        val acts = c.actions ?: return ""
        if (acts.isEmpty()) return ""
        if (acts.size > 1) return acts.joinToString("+") { shortActionName(it, labels) }
        return shortActionName(acts[0], labels)
    }

    private fun shortActionName(a: Action, labels: LabelStyle): String = when (a) {
        Action.LB -> if (labels == LabelStyle.PS) "L1" else "LB"
        Action.RB -> if (labels == LabelStyle.PS) "R1" else "RB"
        Action.LT -> if (labels == LabelStyle.PS) "L2" else "LT"
        Action.RT -> if (labels == LabelStyle.PS) "R2" else "RT"
        Action.VIEW -> if (labels == LabelStyle.PS) "Create" else "VIEW"
        Action.MENU -> if (labels == LabelStyle.PS) "Options" else "MENU"
        else -> a.name
    }

    fun drawGlyph(canvas: Canvas, kind: GlyphKind, cx: Float, cy: Float, diameter: Float, inkArgb: Int) {
        if (kind == GlyphKind.NONE) return
        val r = diameter * 0.24f
        val stroke = max(PadStrokeTokens.MIN_STROKE_PX, diameter * PadStrokeTokens.GLYPH_STROKE_RATIO)
        strokePaint.color = inkArgb
        strokePaint.strokeWidth = stroke
        fillPaint.color = inkArgb

        when (kind) {
            GlyphKind.PS_CROSS -> {
                val d = r * 0.85f
                canvas.drawLine(cx - d, cy - d, cx + d, cy + d, strokePaint)
                canvas.drawLine(cx + d, cy - d, cx - d, cy + d, strokePaint)
            }
            GlyphKind.PS_CIRCLE -> canvas.drawCircle(cx, cy, r * 0.9f, strokePaint)
            GlyphKind.PS_SQUARE -> {
                val d = r * 0.82f
                rect.set(cx - d, cy - d, cx + d, cy + d)
                canvas.drawRoundRect(rect, d * 0.14f, d * 0.14f, strokePaint)
            }
            GlyphKind.PS_TRIANGLE -> {
                val topY = cy - r * 0.95f
                val botY = cy + r * 0.78f
                val halfW = r * 0.96f
                path.reset()
                path.moveTo(cx, topY)
                path.lineTo(cx + halfW, botY)
                path.lineTo(cx - halfW, botY)
                path.close()
                canvas.drawPath(path, strokePaint)
            }
            GlyphKind.ICON_VIEW -> {
                val s = r * 0.72f
                val off = r * 0.30f
                val corner = s * 0.22f
                rect.set(cx - s - off * 0.5f, cy - s - off * 0.5f, cx + s * 0.45f - off * 0.5f, cy + s * 0.45f - off * 0.5f)
                canvas.drawRoundRect(rect, corner, corner, strokePaint)
                rect.set(cx - s * 0.45f + off * 0.5f, cy - s * 0.45f + off * 0.5f, cx + s + off * 0.5f, cy + s + off * 0.5f)
                canvas.drawRoundRect(rect, corner, corner, strokePaint)
            }
            GlyphKind.ICON_GUIDE -> {
                val w = r * 0.95f
                val topY = cy - r * 0.85f
                val midY = cy - r * 0.05f
                val botY = cy + r * 0.82f
                val wallX = w * 0.68f
                path.reset()
                path.moveTo(cx - w, midY)
                path.lineTo(cx, topY)
                path.lineTo(cx + w, midY)
                path.moveTo(cx - wallX, midY - r * 0.08f)
                path.lineTo(cx - wallX, botY)
                path.lineTo(cx + wallX, botY)
                path.lineTo(cx + wallX, midY - r * 0.08f)
                canvas.drawPath(path, strokePaint)
            }
            GlyphKind.ICON_MENU -> {
                val hw = r * 0.95f
                val dy = r * 0.62f
                canvas.drawLine(cx - hw, cy - dy, cx + hw, cy - dy, strokePaint)
                canvas.drawLine(cx - hw, cy, cx + hw, cy, strokePaint)
                canvas.drawLine(cx - hw, cy + dy, cx + hw, cy + dy, strokePaint)
            }
            GlyphKind.ICON_CHROME -> {
                val dotR = max(PadStrokeTokens.MIN_STROKE_PX, diameter * 0.075f)
                val gap = diameter * 0.22f
                canvas.drawCircle(cx - gap, cy, dotR, fillPaint)
                canvas.drawCircle(cx, cy, dotR, fillPaint)
                canvas.drawCircle(cx + gap, cy, dotR, fillPaint)
            }
            GlyphKind.NONE -> Unit
        }
    }

    fun drawDpadChevrons(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        activeBits: Int,
        restInk: Int,
        activeInk: Int,
    ) {
        val offset = radius * PadStrokeTokens.DPAD_CHEVRON_OFFSET_RATIO
        val arm = radius * PadStrokeTokens.DPAD_CHEVRON_SIZE_RATIO
        strokePaint.strokeWidth = max(PadStrokeTokens.MIN_STROKE_PX * 1.25f, radius * 0.085f)

        strokePaint.color = if ((activeBits and Btn.UP) != 0) activeInk else restInk
        drawChevron(canvas, cx, cy - offset, arm, 0)
        strokePaint.color = if ((activeBits and Btn.RIGHT) != 0) activeInk else restInk
        drawChevron(canvas, cx + offset, cy, arm, 1)
        strokePaint.color = if ((activeBits and Btn.DOWN) != 0) activeInk else restInk
        drawChevron(canvas, cx, cy + offset, arm, 2)
        strokePaint.color = if ((activeBits and Btn.LEFT) != 0) activeInk else restInk
        drawChevron(canvas, cx - offset, cy, arm, 3)
    }

    private fun drawChevron(canvas: Canvas, x: Float, y: Float, arm: Float, dir: Int) {
        path.reset()
        when (dir) {
            0 -> {
                path.moveTo(x - arm, y + arm * 0.5f)
                path.lineTo(x, y - arm * 0.5f)
                path.lineTo(x + arm, y + arm * 0.5f)
            }
            1 -> {
                path.moveTo(x - arm * 0.5f, y - arm)
                path.lineTo(x + arm * 0.5f, y)
                path.lineTo(x - arm * 0.5f, y + arm)
            }
            2 -> {
                path.moveTo(x - arm, y - arm * 0.5f)
                path.lineTo(x, y + arm * 0.5f)
                path.lineTo(x + arm, y - arm * 0.5f)
            }
            else -> {
                path.moveTo(x + arm * 0.5f, y - arm)
                path.lineTo(x - arm * 0.5f, y)
                path.lineTo(x + arm * 0.5f, y + arm)
            }
        }
        canvas.drawPath(path, strokePaint)
    }
}
