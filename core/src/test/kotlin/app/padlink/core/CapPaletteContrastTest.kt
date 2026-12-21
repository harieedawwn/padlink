package app.padlink.core

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

class CapPaletteContrastTest {

    @Serializable
    private data class SeedAccent(val id: String, val name: String, val color: String)

    @Serializable
    private data class SeedThemes(
        val accents: List<SeedAccent> = emptyList(),
        val abxyColors: Map<String, String> = emptyMap(),
        val styles: List<String> = emptyList(),
    )

    private fun loadSeedThemes(): SeedThemes {
        val candidates = listOf(
            File("seed/themes.json"),
            File("../seed/themes.json"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate seed/themes.json from ${File(".").absolutePath}")
        val json = Json { ignoreUnknownKeys = true }
        return json.decodeFromString(SeedThemes.serializer(), file.readText())
    }

    @Test
    fun allSeedAccentsAndAbxyMeetContrastRuleAcrossAllStyles() {
        val themes = loadSeedThemes()
        assertTrue(themes.accents.size == 9, "Expected 9 seed accents, got ${themes.accents.size}")
        assertTrue(themes.styles.containsAll(listOf("tinted", "solid", "outline")))

        val allHexes = themes.accents.map { it.id to it.color } +
            themes.abxyColors.map { "abxy_${it.key}" to it.value }

        for ((label, hex) in allHexes) {
            val argb = CapPalette.parseHexArgb(hex, CapPalette.WHITE_INT)
            for (style in themes.styles) {
                val cap = CapPalette.resolveCap(argb, style)
                val surface = if (cap.hasFill) cap.fill else CapPalette.PAD_BG_INT
                val ratio = CapPalette.contrastRatio(cap.ink, surface)
                assertTrue(
                    ratio >= CapPalette.MIN_CONTRAST,
                    "Contrast too low for $label ($hex) style=$style: $ratio < ${CapPalette.MIN_CONTRAST}",
                )
            }
        }
    }

    @Test
    fun customExtremeAccentsMeetContrastRuleAcrossAllStyles() {
        val customColors = listOf(
            "#000000",
            "#FFFFFF",
            "#777777",
            "#808080",
            "#FFFF00",
            "#00FFFF",
            "#FF00FF",
            "#0A1430",
            "#1A1A1A",
            "#D9E2EC",
            "#FF3B30",
            "#0044FF",
        )
        val styles = listOf("tinted", "solid", "outline")
        for (hex in customColors) {
            val argb = CapPalette.parseHexArgb(hex, CapPalette.WHITE_INT)
            for (style in styles) {
                val cap = CapPalette.resolveCap(argb, style)
                val surface = if (cap.hasFill) cap.fill else CapPalette.PAD_BG_INT
                val ratio = CapPalette.contrastRatio(cap.ink, surface)
                assertTrue(
                    ratio >= CapPalette.MIN_CONTRAST,
                    "Custom contrast failed for $hex style=$style: $ratio",
                )
            }
        }

        val chrome = CapPalette.chromeCap()
        assertTrue(CapPalette.contrastRatio(chrome.ink, chrome.fill) >= CapPalette.MIN_CONTRAST)
    }

    @Test
    fun hslRoundTripPreservesColour() {
        val samples = listOf(0xFFF2B134.toInt(), 0xFF3CC7B5.toInt(), 0xFF6AA5FF.toInt(), 0xFFF0525A.toInt())
        for (orig in samples) {
            val (h, s, l) = CapPalette.argbToHsl(orig)
            val rebuilt = CapPalette.hslToArgb(h, s, l)
            assertTrue(abs(CapPalette.red(orig) - CapPalette.red(rebuilt)) <= 2)
            assertTrue(abs(CapPalette.green(orig) - CapPalette.green(rebuilt)) <= 2)
            assertTrue(abs(CapPalette.blue(orig) - CapPalette.blue(rebuilt)) <= 2)
        }
    }
}
