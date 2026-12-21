package app.padlink.data

import app.padlink.core.Layout
import app.padlink.core.LayoutCodec

/**
 * Pure list operations for managing layouts on Home and Editor.
 */
object LayoutListOps {
    val PRESET_IDS: Set<String> = setOf("full", "race", "arcade")

    fun isPreset(id: String): Boolean = id in PRESET_IDS

    fun uniqueLayoutId(base: String, existing: List<Layout>): String {
        val ids = existing.mapTo(HashSet()) { it.id }
        val cleanBase = base.ifBlank { "layout" }
        if (cleanBase !in ids) return cleanBase
        var n = 2
        while ("${cleanBase}_$n" in ids) n++
        return "${cleanBase}_$n"
    }

    fun prepareEditCopyIfPreset(
        layouts: List<Layout>,
        id: String,
        customNameFormat: String,
    ): Pair<List<Layout>, String> {
        val target = layouts.firstOrNull { it.id == id } ?: return layouts to id
        if (!isPreset(target.id)) return layouts to target.id
        val copyId = uniqueLayoutId("${target.id}_custom", layouts)
        val copy = target.copy(id = copyId, name = String.format(customNameFormat, target.name))
        val idx = layouts.indexOfFirst { it.id == id }
        val next = layouts.toMutableList().apply { add(idx + 1, copy) }
        return next to copyId
    }

    fun rename(layouts: List<Layout>, id: String, newName: String): List<Layout> =
        layouts.map { if (it.id == id) it.copy(name = newName) else it }

    fun duplicate(
        layouts: List<Layout>,
        id: String,
        copyNameFormat: String,
    ): List<Layout> {
        val idx = layouts.indexOfFirst { it.id == id }
        if (idx < 0) return layouts
        val orig = layouts[idx]
        val copyId = uniqueLayoutId("${orig.id}_copy", layouts)
        val copy = orig.copy(id = copyId, name = String.format(copyNameFormat, orig.name))
        return layouts.toMutableList().apply { add(idx + 1, copy) }
    }

    fun removeWithIndex(layouts: List<Layout>, id: String): Pair<List<Layout>, Pair<Int, Layout>?> {
        val idx = layouts.indexOfFirst { it.id == id }
        if (idx < 0) return layouts to null
        val removed = layouts[idx]
        val next = layouts.toMutableList().apply { removeAt(idx) }
        return next to (idx to removed)
    }

    fun restore(layouts: List<Layout>, index: Int, layout: Layout): List<Layout> {
        if (layouts.any { it.id == layout.id }) return layouts
        val safeIdx = index.coerceIn(0, layouts.size)
        return layouts.toMutableList().apply { add(safeIdx, layout) }
    }

    fun createNew(layouts: List<Layout>, defaultName: String): Pair<List<Layout>, String> {
        val newId = uniqueLayoutId("custom", layouts)
        val created = Layout(id = newId, name = defaultName)
        return (layouts + created) to newId
    }

    fun replaceOrAppend(layouts: List<Layout>, updated: Layout): List<Layout> {
        val idx = layouts.indexOfFirst { it.id == updated.id }
        return if (idx >= 0) {
            layouts.toMutableList().apply { this[idx] = updated }
        } else {
            layouts + updated
        }
    }

    fun importFromJson(existing: List<Layout>, raw: String): Pair<List<Layout>, Int> {
        val parsed = try {
            LayoutCodec.decodeLayouts(raw)
        } catch (_: Exception) {
            listOf(LayoutCodec.decodeSingle(raw))
        }
        val next = existing.toMutableList()
        var added = 0
        for (item in parsed) {
            val id = uniqueLayoutId(item.id, next)
            next.add(item.copy(id = id))
            added++
        }
        return next to added
    }
}
