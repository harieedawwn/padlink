package app.padlink.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LayoutAndPresetsTest {
    private fun readPresetsJson(): String {
        val stream = javaClass.classLoader.getResourceAsStream("presets.json")
            ?: error("presets.json not found in test resources")
        return stream.bufferedReader().use { it.readText() }
    }

    @Test
    fun layoutRoundTrip() {
        val original = Layout(
            id = "custom_1",
            name = "Bố cục thử nghiệm",
            landscape = listOf(
                Control(
                    id = "a",
                    kind = ControlKind.BUTTON,
                    actions = listOf(Action.A, Action.B),
                    a = "RB",
                    x = 20f,
                    y = 30f,
                    w = 18f,
                    h = 18f,
                    shape = ControlShape.CIRCLE,
                    mode = ControlMode.TURBO,
                ),
                Control(
                    id = "stick_l",
                    kind = ControlKind.STICK,
                    side = StickSide.L,
                    a = "LB",
                    x = 30f,
                    y = 40f,
                    w = 42f,
                    h = 42f,
                    dz = 0.12f,
                    curve = 1.4f,
                ),
            ),
            portrait = listOf(
                Control(
                    id = "lt",
                    kind = ControlKind.TRIGGER,
                    actions = listOf(Action.LT),
                    a = "LB",
                    x = 18f,
                    y = 90f,
                    w = 24f,
                    h = 16f,
                    shape = ControlShape.PILL,
                    mode = ControlMode.SLIDE,
                ),
            ),
            theme = LayoutTheme(accent = "cobalt", style = "solid", perAbxy = true),
            labels = LabelStyle.PS,
            opacity = 0.75f,
            floatingSticks = true,
            volUp = Action.LB,
            volDown = Action.RB,
            stickCompL = 0.24f,
            stickCompR = 0.18f,
        )

        val encoded = LayoutCodec.encodeFile(listOf(original))
        val decoded = LayoutCodec.decodeLayouts(encoded)
        assertEquals(listOf(original), decoded)
    }

    @Test
    fun codecIgnoresUnknownKeysClampsAndRejectsInvalid() {
        val raw = """
            {"schema":1,"extraTop":true,"layouts":[
              {"id":"t1","name":"Test","unknownField":123,"opacity":0.1,"landscape":[
                {"id":"c1","kind":"button","actions":["A"],"a":"ZZ","x":10,"y":10,"w":2,"h":200,"extra":9}
              ]}
            ]}
        """.trimIndent()
        val layouts = LayoutCodec.decodeLayouts(raw)
        assertEquals(1, layouts.size)
        assertEquals(0.3f, layouts[0].opacity)
        val c = layouts[0].landscape[0]
        assertEquals("CC", c.a)
        assertEquals(6f, c.w)
        assertEquals(100f, c.h)

        assertFailsWith<IllegalArgumentException> {
            LayoutCodec.decodeLayouts("""{"schema":1,"layouts":[]}""")
        }
        assertFailsWith<IllegalArgumentException> {
            LayoutCodec.decodeLayouts("{not valid json")
        }
    }

    @Test
    fun presetsHaveNoOverlapAtFourAspectRatios() {
        val presets = LayoutCodec.decodeLayouts(readPresetsJson())
        assertEquals(3, presets.size)

        val ratios = listOf(16.0 / 9.0, 18.0 / 9.0, 19.5 / 9.0, 21.0 / 9.0)
        for (preset in presets) {
            for (ratio in ratios) {
                val landArea = PlayArea(0f, 0f, (1000.0 * ratio).toFloat(), 1000f)
                assertNoOverlaps("${preset.id} landscape ratio=$ratio", preset.landscape, landArea)

                val portArea = PlayArea(0f, 0f, 1000f, (1000.0 * ratio).toFloat())
                assertNoOverlaps("${preset.id} portrait ratio=$ratio", preset.portrait, portArea)
            }
        }
    }

    private fun assertNoOverlaps(label: String, controls: List<Control>, area: PlayArea) {
        val rects = controls.map { Geometry.toRect(it, area) }
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                assertFalse(
                    rects[i].overlaps(rects[j]),
                    "Overlap in $label between ${controls[i].id} and ${controls[j].id}",
                )
            }
        }
        assertTrue(controls.isNotEmpty(), "$label has no controls")
    }
}
