package app.padlink.ui.common

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import app.padlink.core.Control
import app.padlink.core.ControlKind
import app.padlink.core.ControlMode
import app.padlink.core.ControlRect
import app.padlink.core.ControlShape
import app.padlink.core.Curves
import app.padlink.core.Geometry
import app.padlink.core.Layout
import app.padlink.core.LayoutCodec
import app.padlink.core.PlayArea
import app.padlink.ui.theme.PadColors
import app.padlink.ui.theme.PadPalette
import app.padlink.ui.theme.PadStrokeTokens
import app.padlink.ui.theme.ThemeCatalogSpec
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Reusable zero-allocation Canvas renderer for a PadLink layout.
 * Shared by PadView (Play), Home live previews, and Editor.
 */
class PadRenderer {
    companion object {
        const val CHROME_CONTROL_ID = "chrome"
        private const val MAX_CONTROLS = LayoutCodec.MAX_CONTROLS_PER_ORIENTATION
    }

    private val slots = Array(MAX_CONTROLS) { PadSlot() }
    private val glyphs = PadGlyphs()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val scratchRectF = RectF()
    private val clipPath = Path()

    var controlCount: Int = 0
        private set
    var playArea: PlayArea = PlayArea(0f, 0f, 100f, 100f)
        private set
    var showChrome: Boolean = true
    var chromeRect: ControlRect = ControlRect(0f, 0f, 0f, 0f, isCircular = true)
        private set
    var chromePressAnim: Float = 0f

    private var opacity: Float = 1f
    private var rimStrokePx: Float = PadStrokeTokens.MIN_STROKE_PX

    fun configure(
        layout: Layout,
        controls: List<Control>,
        area: PlayArea,
        isLandscape: Boolean,
        catalog: ThemeCatalogSpec,
        defaultAccentId: String,
        defaultStyle: String,
    ) {
        playArea = area
        opacity = layout.opacity.coerceIn(0.3f, 1f)
        val style = layout.theme?.style ?: defaultStyle
        val rimRatio = if (style == "outline") PadStrokeTokens.OUTLINE_RIM_RATIO_U else PadStrokeTokens.RIM_RATIO_U
        rimStrokePx = max(PadStrokeTokens.MIN_STROKE_PX, area.u * rimRatio)

        val layoutAccent = PadSlot.resolveAccentArgb(layout.theme?.accent ?: defaultAccentId, catalog)
        val perAbxy = layout.theme?.perAbxy == true

        val count = controls.size.coerceAtMost(MAX_CONTROLS)
        controlCount = count
        for (i in 0 until count) {
            val c = controls[i]
            val s = slots[i]
            val r = Geometry.toRect(c, area)
            s.control = c; s.rect = r
            s.colors = PadPalette.resolveCap(PadSlot.resolveControlAccent(c, layoutAccent, perAbxy, catalog), style)
            s.glyph = glyphs.resolveGlyph(c, layout.labels)
            s.label = if (s.glyph == GlyphKind.NONE) glyphs.resolveLabel(c, layout.labels) else ""
            s.cornerRadius = PadSlot.computeCornerRadius(c, r)
            s.pressAnim = 0f; s.stickBaseX = r.cx; s.stickBaseY = r.cy
            s.stickOutX = 0f; s.stickOutY = 0f; s.triggerVal = 0f; s.dpadBits = 0; s.toggled = false

            if (s.label.isNotEmpty()) {
                val scale = when {
                    s.label.length <= 1 -> 0.48f
                    s.label.length == 2 -> 0.40f
                    s.label.length == 3 -> 0.34f
                    else -> 0.26f
                }
                s.textSizePx = max(8f, min(r.w, r.h) * scale)
                textPaint.textSize = s.textSizePx
                val fm = textPaint.fontMetrics
                s.textYOffset = -(fm.ascent + fm.descent) * 0.5f
            }
        }

        val chromeCtrl = Control(
            id = CHROME_CONTROL_ID, kind = ControlKind.BUTTON,
            a = if (isLandscape) "CB" else "CT", x = 0f, y = if (isLandscape) 7f else 9f,
            w = 10f, h = 10f, shape = ControlShape.CIRCLE,
        )
        chromeRect = Geometry.toRect(chromeCtrl, area)
        chromePressAnim = 0f
    }

    fun setControlVisual(
        index: Int, pressAnim: Float, stickBaseX: Float, stickBaseY: Float,
        stickOutX: Float, stickOutY: Float, triggerVal: Float, dpadBits: Int, toggled: Boolean,
    ) {
        if (index !in 0 until controlCount) return
        val s = slots[index]
        s.pressAnim = pressAnim; s.stickBaseX = stickBaseX; s.stickBaseY = stickBaseY
        s.stickOutX = stickOutX; s.stickOutY = stickOutY; s.triggerVal = triggerVal
        s.dpadBits = dpadBits; s.toggled = toggled
    }

    fun hitTestChrome(x: Float, y: Float): Boolean =
        showChrome && chromeRect.distanceToEdge(x, y) <= playArea.u * 2.5f

    fun getControlDirtyBounds(index: Int, out: Rect) {
        if (index !in 0 until controlCount) { out.setEmpty(); return }
        val s = slots[index]
        val r = s.rect
        val pad = rimStrokePx * 2f + 4f
        if (s.control?.kind == ControlKind.STICK) {
            val half = r.w * 0.5f + pad
            out.set(
                floor(min(r.left, s.stickBaseX - half) - pad).toInt(),
                floor(min(r.top, s.stickBaseY - half) - pad).toInt(),
                ceil(max(r.right, s.stickBaseX + half) + pad).toInt(),
                ceil(max(r.bottom, s.stickBaseY + half) + pad).toInt(),
            )
        } else {
            out.set(floor(r.left - pad).toInt(), floor(r.top - pad).toInt(), ceil(r.right + pad).toInt(), ceil(r.bottom + pad).toInt())
        }
    }

    fun getChromeDirtyBounds(out: Rect) {
        val r = chromeRect
        val pad = rimStrokePx * 2f + 4f
        out.set(floor(r.left - pad).toInt(), floor(r.top - pad).toInt(), ceil(r.right + pad).toInt(), ceil(r.bottom + pad).toInt())
    }

    fun draw(canvas: Canvas) {
        canvas.drawColor(PadColors.PAD_BG_INT)
        for (i in 0 until controlCount) {
            val s = slots[i]
            val c = s.control ?: continue
            when (c.kind) {
                ControlKind.STICK -> drawStick(canvas, s)
                ControlKind.DPAD -> drawDpad(canvas, s)
                ControlKind.TRIGGER -> drawTrigger(canvas, s, c)
                ControlKind.BUTTON -> drawButton(canvas, s, c)
            }
        }
        if (showChrome) drawChrome(canvas)
    }

    private fun drawButton(canvas: Canvas, s: PadSlot, c: Control) {
        val r = s.rect
        val p = s.pressAnim
        val scale = 1f - (1f - PadStrokeTokens.PRESSED_SCALE) * p
        val fillColor = PadPalette.lerpArgb(s.colors.fill, s.colors.pressedFill, p)
        val rimColor = PadPalette.lerpArgb(s.colors.rim, s.colors.pressedRim, if (s.toggled) max(p, 0.8f) else p)
        val inkColor = PadPalette.withAlpha(s.colors.ink, opacity)

        canvas.save()
        if (scale != 1f) canvas.scale(scale, scale, r.cx, r.cy)
        drawCapShape(canvas, c.effectiveShape(), r, s.cornerRadius, fillColor, rimColor, s.colors.hasFill || p > 0.01f)
        if (s.glyph != GlyphKind.NONE) {
            glyphs.drawGlyph(canvas, s.glyph, r.cx, r.cy, min(r.w, r.h), inkColor)
        } else if (s.label.isNotEmpty()) {
            textPaint.color = inkColor; textPaint.textSize = s.textSizePx
            canvas.drawText(s.label, r.cx, r.cy + s.textYOffset, textPaint)
        }
        canvas.restore()
    }

    private fun drawTrigger(canvas: Canvas, s: PadSlot, c: Control) {
        val mode = c.effectiveMode()
        if (mode == ControlMode.TAP) { drawButton(canvas, s, c); return }
        val r = s.rect
        scratchRectF.set(r.left, r.top, r.right, r.bottom)
        if (s.colors.hasFill) {
            fillPaint.color = PadPalette.withAlpha(s.colors.fill, opacity)
            canvas.drawRoundRect(scratchRectF, s.cornerRadius, s.cornerRadius, fillPaint)
        }
        if (s.triggerVal > 0.005f) {
            val v = s.triggerVal.coerceIn(0f, 1f)
            canvas.save()
            clipPath.reset()
            clipPath.addRoundRect(scratchRectF, s.cornerRadius, s.cornerRadius, Path.Direction.CW)
            canvas.clipPath(clipPath)
            fillPaint.color = PadPalette.withAlpha(s.colors.triggerFill, opacity)
            val inv = mode == ControlMode.SLIDE_INV
            if (r.h >= r.w) {
                val fillH = r.h * v
                if (inv) scratchRectF.set(r.left, r.top, r.right, r.top + fillH)
                else scratchRectF.set(r.left, r.bottom - fillH, r.right, r.bottom)
            } else {
                val fillW = r.w * v
                if (inv) scratchRectF.set(r.right - fillW, r.top, r.right, r.bottom)
                else scratchRectF.set(r.left, r.top, r.left + fillW, r.bottom)
            }
            canvas.drawRect(scratchRectF, fillPaint)
            canvas.restore()
        }
        rimPaint.color = PadPalette.withAlpha(PadPalette.lerpArgb(s.colors.rim, s.colors.pressedRim, s.triggerVal), opacity)
        rimPaint.strokeWidth = rimStrokePx
        scratchRectF.set(r.left, r.top, r.right, r.bottom)
        canvas.drawRoundRect(scratchRectF, s.cornerRadius, s.cornerRadius, rimPaint)
        if (s.label.isNotEmpty()) {
            textPaint.color = PadPalette.withAlpha(s.colors.ink, opacity); textPaint.textSize = s.textSizePx
            canvas.drawText(s.label, r.cx, r.cy + s.textYOffset, textPaint)
        }
    }

    private fun drawDpad(canvas: Canvas, s: PadSlot) {
        val r = s.rect; val p = s.pressAnim
        drawCapShape(
            canvas, ControlShape.CIRCLE, r, r.radius,
            PadPalette.lerpArgb(s.colors.fill, s.colors.pressedFill, p * 0.45f),
            PadPalette.lerpArgb(s.colors.rim, s.colors.pressedRim, p), s.colors.hasFill,
        )
        glyphs.drawDpadChevrons(
            canvas, r.cx, r.cy, r.radius, s.dpadBits,
            PadPalette.withAlpha(s.colors.ink, opacity * 0.85f),
            PadPalette.withAlpha(PadPalette.brighten(s.colors.ink, 0.35f), opacity),
        )
    }

    private fun drawStick(canvas: Canvas, s: PadSlot) {
        val r = s.rect; val radius = r.radius; val p = s.pressAnim
        if (s.colors.hasFill) {
            fillPaint.color = PadPalette.withAlpha(s.colors.fill, opacity)
            canvas.drawCircle(s.stickBaseX, s.stickBaseY, radius, fillPaint)
        }
        rimPaint.color = PadPalette.withAlpha(PadPalette.lerpArgb(s.colors.rim, s.colors.pressedRim, p), opacity)
        rimPaint.strokeWidth = rimStrokePx
        canvas.drawCircle(s.stickBaseX, s.stickBaseY, radius, rimPaint)

        val travel = 0.5f * r.w * Curves.STICK_TRAVEL_RATIO * 0.72f
        val knobR = radius * PadStrokeTokens.STICK_KNOB_RATIO
        fillPaint.color = PadPalette.withAlpha(
            PadPalette.lerpArgb(s.colors.knobFill, PadPalette.brighten(s.colors.knobFill, 0.14f), p), opacity,
        )
        canvas.drawCircle(s.stickBaseX + s.stickOutX * travel, s.stickBaseY - s.stickOutY * travel, knobR, fillPaint)
    }

    private fun drawChrome(canvas: Canvas) {
        val r = chromeRect; val p = chromePressAnim
        fillPaint.color = PadPalette.lerpArgb(PadSlot.CHROME_CAPS.fill, PadSlot.CHROME_CAPS.pressedFill, p)
        canvas.drawCircle(r.cx, r.cy, r.radius, fillPaint)
        rimPaint.color = PadPalette.lerpArgb(PadSlot.CHROME_CAPS.rim, PadSlot.CHROME_CAPS.pressedRim, p)
        rimPaint.strokeWidth = max(PadStrokeTokens.MIN_STROKE_PX, rimStrokePx * 0.85f)
        canvas.drawCircle(r.cx, r.cy, r.radius, rimPaint)
        glyphs.drawGlyph(canvas, GlyphKind.ICON_CHROME, r.cx, r.cy, r.w, PadSlot.CHROME_CAPS.ink)
    }

    private fun drawCapShape(
        canvas: Canvas, shape: ControlShape, r: ControlRect, cornerR: Float,
        fillArgb: Int, rimArgb: Int, drawFill: Boolean,
    ) {
        if (shape == ControlShape.CIRCLE) {
            val isOval = kotlin.math.abs(r.w - r.h) > 0.5f
            if (isOval) {
                scratchRectF.set(r.left, r.top, r.right, r.bottom)
                if (drawFill) { fillPaint.color = PadPalette.withAlpha(fillArgb, opacity); canvas.drawOval(scratchRectF, fillPaint) }
                rimPaint.color = PadPalette.withAlpha(rimArgb, opacity); rimPaint.strokeWidth = rimStrokePx
                canvas.drawOval(scratchRectF, rimPaint)
            } else {
                if (drawFill) { fillPaint.color = PadPalette.withAlpha(fillArgb, opacity); canvas.drawCircle(r.cx, r.cy, r.radius, fillPaint) }
                rimPaint.color = PadPalette.withAlpha(rimArgb, opacity); rimPaint.strokeWidth = rimStrokePx
                canvas.drawCircle(r.cx, r.cy, r.radius, rimPaint)
            }
        } else {
            scratchRectF.set(r.left, r.top, r.right, r.bottom)
            if (drawFill) { fillPaint.color = PadPalette.withAlpha(fillArgb, opacity); canvas.drawRoundRect(scratchRectF, cornerR, cornerR, fillPaint) }
            rimPaint.color = PadPalette.withAlpha(rimArgb, opacity); rimPaint.strokeWidth = rimStrokePx
            canvas.drawRoundRect(scratchRectF, cornerR, cornerR, rimPaint)
        }
    }
}
