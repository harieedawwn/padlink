package app.padlink.ui.theme

import android.content.res.AssetManager
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class AccentSpec(
    val id: String,
    val name: String,
    val color: String,
)

@Serializable
data class ThemeDefaultSpec(
    val accent: String = "amber",
    val style: String = "tinted",
)

@Serializable
data class ThemeCatalogSpec(
    val default: ThemeDefaultSpec = ThemeDefaultSpec(),
    val accents: List<AccentSpec> = emptyList(),
    val abxyColors: Map<String, String> = emptyMap(),
    val styles: List<String> = emptyList(),
)

object ThemeCatalog {
    private val json = Json { ignoreUnknownKeys = true }

    fun load(assets: AssetManager): ThemeCatalogSpec {
        return try {
            val raw = assets.open("themes.json").bufferedReader().use { it.readText() }
            json.decodeFromString(ThemeCatalogSpec.serializer(), raw)
        } catch (_: Exception) {
            ThemeCatalogSpec()
        }
    }

    fun parseHexColor(hex: String?, fallback: Color = PadColors.AccentDefault): Color {
        if (hex.isNullOrBlank()) return fallback
        val clean = hex.trim().removePrefix("#")
        val value = clean.toLongOrNull(16) ?: return fallback
        return when (clean.length) {
            6 -> Color(0xFF000000L or value)
            8 -> Color(value)
            else -> fallback
        }
    }

    fun accentColor(catalog: ThemeCatalogSpec, id: String): Color {
        val hex = catalog.accents.firstOrNull { it.id == id }?.color
        return parseHexColor(hex, PadColors.AccentDefault)
    }
}
