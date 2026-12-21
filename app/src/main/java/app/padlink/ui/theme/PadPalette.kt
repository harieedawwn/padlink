package app.padlink.ui.theme

import app.padlink.core.CapPalette

typealias CapColorSet = app.padlink.core.CapColorSet

/**
 * Delegates to pure-Kotlin [CapPalette] in :core so all cap contrast and colour math is unit-tested.
 */
object PadPalette {
    fun resolveCap(accentArgb: Int, style: String): CapColorSet = CapPalette.resolveCap(accentArgb, style)
    fun chromeCap(): CapColorSet = CapPalette.chromeCap()
    fun parseHexArgb(hex: String?, fallback: Int): Int = CapPalette.parseHexArgb(hex, fallback)
    fun withAlpha(argb: Int, alphaFraction: Float): Int = CapPalette.withAlpha(argb, alphaFraction)
    fun lerpArgb(a: Int, b: Int, t: Float): Int = CapPalette.lerpArgb(a, b, t)
    fun brighten(argb: Int, amount: Float): Int = CapPalette.brighten(argb, amount)
    fun ensureContrast(ink: Int, surface: Int): Int = CapPalette.ensureContrast(ink, surface)
}
