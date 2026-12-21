package app.padlink.core

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

object LayoutCodec {
    const val MIN_CONTROL_SIZE = 6f
    const val MAX_CONTROL_SIZE = 100f
    const val MAX_CONTROLS_PER_ORIENTATION = 40
    const val MIN_OPACITY = 0.3f
    const val MAX_OPACITY = 1.0f

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        prettyPrint = false
    }

    private val validH = charArrayOf('L', 'C', 'R')
    private val validV = charArrayOf('T', 'C', 'B')

    fun decodeFile(raw: String): LayoutFile {
        val parsed = try {
            json.decodeFromString(LayoutFile.serializer(), raw)
        } catch (e: SerializationException) {
            throw IllegalArgumentException("Invalid layout file JSON: ${e.message}", e)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid layout file: ${e.message}", e)
        }
        val clean = parsed.layouts.mapNotNull { sanitizeLayout(it) }
        if (clean.isEmpty()) {
            throw IllegalArgumentException("Layout file does not contain any valid layout.")
        }
        return LayoutFile(schema = if (parsed.schema > 0) parsed.schema else 1, layouts = clean)
    }

    fun decodeLayouts(raw: String): List<Layout> = decodeFile(raw).layouts

    fun decodeSingle(raw: String): Layout {
        val parsed = try {
            json.decodeFromString(Layout.serializer(), raw)
        } catch (e: SerializationException) {
            throw IllegalArgumentException("Invalid layout JSON: ${e.message}", e)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid layout: ${e.message}", e)
        }
        return sanitizeLayout(parsed)
            ?: throw IllegalArgumentException("Layout is missing required id or name.")
    }

    fun encodeFile(layouts: List<Layout>, schema: Int = 1): String =
        json.encodeToString(LayoutFile.serializer(), LayoutFile(schema = schema, layouts = layouts))

    fun encodeSingle(layout: Layout): String =
        json.encodeToString(Layout.serializer(), layout)

    fun sanitizeLayout(layout: Layout): Layout? {
        if (layout.id.isBlank() || layout.name.isBlank()) return null
        return layout.copy(
            landscape = layout.landscape.take(MAX_CONTROLS_PER_ORIENTATION).map { sanitizeControl(it) },
            portrait = layout.portrait.take(MAX_CONTROLS_PER_ORIENTATION).map { sanitizeControl(it) },
            opacity = layout.opacity.coerceIn(MIN_OPACITY, MAX_OPACITY),
            stickCompL = layout.stickCompL.coerceIn(0f, Layout.MAX_STICK_COMP),
            stickCompR = layout.stickCompR.coerceIn(0f, Layout.MAX_STICK_COMP),
        )
    }

    fun sanitizeControl(c: Control): Control {
        val anchor = if (c.a.length == 2 && c.a[0] in validH && c.a[1] in validV) c.a else "CC"
        return c.copy(
            a = anchor,
            w = c.w.coerceIn(MIN_CONTROL_SIZE, MAX_CONTROL_SIZE),
            h = c.h.coerceIn(MIN_CONTROL_SIZE, MAX_CONTROL_SIZE),
            dz = c.dz?.coerceIn(0f, 0.5f),
            curve = c.curve?.coerceIn(0.5f, 2.5f),
        )
    }
}
