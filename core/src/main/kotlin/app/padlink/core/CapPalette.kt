package app.padlink.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Resolved ARGB colours for a single control cap in rest and pressed states.
 * Guarantees ink contrast >= 4.5:1 against the cap surface.
 */
data class CapColorSet(
    val fill: Int,
    val rim: Int,
    val ink: Int,
    val pressedFill: Int,
    val pressedRim: Int,
    val knobFill: Int,
    val triggerFill: Int,
    val hasFill: Boolean,
)

/**
 * Pure-Kotlin colour math for PadLink caps and themes.
 * No Android imports so contrast rules can be unit-tested in :core.
 */
object CapPalette {
    const val MIN_CONTRAST = 4.5
    const val PAD_BG_INT = 0xFF000000.toInt()
    const val PAD_TINT_BASE_INT = 0xFF0B0B0C.toInt()
    const val CHROME_FILL_INT = 0xFF1B1B1E.toInt()
    const val CHROME_RIM_INT = 0xFF3A3A40.toInt()
    const val CHROME_INK_INT = 0xFF9A9AA0.toInt()
    const val BLACK_INT = 0xFF000000.toInt()
    const val WHITE_INT = 0xFFFFFFFF.toInt()
    const val PRESSED_BRIGHTEN = 0.18f

    fun resolveCap(accentArgb: Int, style: String): CapColorSet {
        val accent = accentArgb or 0xFF000000.toInt()
        return when (style) {
            "solid" -> {
                val fill = accent
                val rim = mix(accent, BLACK_INT, 0.25f)
                val rawInk = mix(accent, BLACK_INT, 0.82f)
                val ink = ensureContrast(rawInk, fill)
                val pressedFill = brighten(fill, PRESSED_BRIGHTEN)
                val pressedRim = brighten(rim, PRESSED_BRIGHTEN)
                val knob = mix(accent, WHITE_INT, 0.72f)
                val trigFill = mix(accent, WHITE_INT, 0.28f)
                CapColorSet(fill, rim, ink, pressedFill, pressedRim, knob, trigFill, hasFill = true)
            }
            "outline" -> {
                val bg = PAD_BG_INT
                val rim = accent
                val ink = ensureContrast(accent, bg)
                val pressedFill = mix(bg, accent, 0.22f)
                val pressedRim = brighten(rim, PRESSED_BRIGHTEN)
                val knob = accent
                val trigFill = mix(bg, accent, 0.35f)
                CapColorSet(bg, rim, ink, pressedFill, pressedRim, knob, trigFill, hasFill = false)
            }
            else -> { // tinted (default)
                val base = PAD_TINT_BASE_INT
                val fill = mix(base, accent, 0.20f)
                val rim = mix(base, accent, 0.55f)
                val ink = ensureContrast(accent, fill)
                val pressedFill = brighten(fill, PRESSED_BRIGHTEN)
                val pressedRim = brighten(rim, PRESSED_BRIGHTEN)
                val knob = accent
                val trigFill = mix(base, accent, 0.50f)
                CapColorSet(fill, rim, ink, pressedFill, pressedRim, knob, trigFill, hasFill = true)
            }
        }
    }

    fun chromeCap(): CapColorSet {
        val fill = CHROME_FILL_INT
        val rim = CHROME_RIM_INT
        val ink = ensureContrast(CHROME_INK_INT, fill)
        return CapColorSet(
            fill = fill,
            rim = rim,
            ink = ink,
            pressedFill = brighten(fill, PRESSED_BRIGHTEN),
            pressedRim = brighten(rim, PRESSED_BRIGHTEN),
            knobFill = ink,
            triggerFill = rim,
            hasFill = true,
        )
    }

    fun alpha(argb: Int): Int = (argb ushr 24) and 0xFF
    fun red(argb: Int): Int = (argb ushr 16) and 0xFF
    fun green(argb: Int): Int = (argb ushr 8) and 0xFF
    fun blue(argb: Int): Int = argb and 0xFF

    fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a.coerceIn(0, 255) shl 24) or
            (r.coerceIn(0, 255) shl 16) or
            (g.coerceIn(0, 255) shl 8) or
            b.coerceIn(0, 255))

    fun parseHexArgb(hex: String?, fallback: Int): Int {
        if (hex.isNullOrBlank()) return fallback
        val clean = hex.trim().removePrefix("#")
        val parsed = clean.toLongOrNull(16) ?: return fallback
        return when (clean.length) {
            6 -> (0xFF000000L or parsed).toInt()
            8 -> parsed.toInt()
            else -> fallback
        }
    }

    fun formatHexRgb(argb: Int): String =
        "#%02X%02X%02X".format(red(argb), green(argb), blue(argb))

    fun withAlpha(argb: Int, alphaFraction: Float): Int {
        val origAlpha = alpha(argb)
        val a = (origAlpha * alphaFraction.coerceIn(0f, 1f) + 0.5f).toInt().coerceIn(0, 255)
        return (argb and 0x00FFFFFF) or (a shl 24)
    }

    fun lerpArgb(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        val aa = alpha(a)
        val ra = red(a)
        val ga = green(a)
        val ba = blue(a)
        val ab = alpha(b)
        val rb = red(b)
        val gb = green(b)
        val bb = blue(b)
        return argb(
            (aa + (ab - aa) * k + 0.5f).toInt(),
            (ra + (rb - ra) * k + 0.5f).toInt(),
            (ga + (gb - ga) * k + 0.5f).toInt(),
            (ba + (bb - ba) * k + 0.5f).toInt(),
        )
    }

    fun mix(a: Int, b: Int, ratioB: Float): Int = lerpArgb(a, b, ratioB)

    fun brighten(argb: Int, amount: Float): Int = mix(argb, WHITE_INT, amount)

    /**
     * Adjusts [ink] toward white or black until contrastRatio(result, [surface]) >= 4.5:1.
     */
    fun ensureContrast(ink: Int, surface: Int): Int {
        if (contrastRatio(ink, surface) >= MIN_CONTRAST) return ink
        val whiteContrast = contrastRatio(WHITE_INT, surface)
        val blackContrast = contrastRatio(BLACK_INT, surface)
        val target = if (whiteContrast >= blackContrast) WHITE_INT else BLACK_INT
        var lo = 0f
        var hi = 1f
        var best = target
        repeat(12) {
            val mid = (lo + hi) * 0.5f
            val candidate = mix(ink, target, mid)
            if (contrastRatio(candidate, surface) >= MIN_CONTRAST) {
                best = candidate
                hi = mid
            } else {
                lo = mid
            }
        }
        return best
    }

    fun contrastRatio(c1: Int, c2: Int): Double {
        val l1 = relativeLuminance(c1)
        val l2 = relativeLuminance(c2)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    fun hslToArgb(hueDeg: Float, saturation: Float, lightness: Float): Int {
        val h = ((hueDeg % 360f) + 360f) % 360f
        val s = saturation.coerceIn(0f, 1f)
        val l = lightness.coerceIn(0f, 1f)
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c * 0.5f
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return argb(
            255,
            ((r1 + m) * 255f + 0.5f).toInt(),
            ((g1 + m) * 255f + 0.5f).toInt(),
            ((b1 + m) * 255f + 0.5f).toInt(),
        )
    }

    /** Returns Triple(hueDeg 0..360, saturation 0..1, lightness 0..1). */
    fun argbToHsl(argb: Int): Triple<Float, Float, Float> {
        val r = red(argb) / 255f
        val g = green(argb) / 255f
        val b = blue(argb) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val d = maxC - minC
        val l = (maxC + minC) * 0.5f
        if (d < 1e-5f) return Triple(0f, 0f, l)
        val s = d / (1f - abs(2f * l - 1f)).coerceAtLeast(1e-5f)
        val h = when (maxC) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * (((b - r) / d) + 2f)
            else -> 60f * (((r - g) / d) + 4f)
        }
        return Triple(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    }

    private fun relativeLuminance(argb: Int): Double {
        val r = linearize(red(argb) / 255.0)
        val g = linearize(green(argb) / 255.0)
        val b = linearize(blue(argb) / 255.0)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun linearize(channel: Double): Double =
        if (channel <= 0.03928) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
}
