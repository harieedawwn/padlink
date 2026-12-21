package app.padlink.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LayoutShareRoundTripTest {
    @Test
    fun exportThenImportSingleLayoutPreservesEquality() {
        val original = Layout(
            id = "custom_pro",
            name = "Bố cục đua xe tuỳ chỉnh",
            theme = LayoutTheme(
                accent = "emerald",
                style = "solid",
                perAbxy = true,
            ),
            opacity = 0.85f,
            labels = LabelStyle.PS,
            floatingSticks = true,
            volUp = Action.RB,
            volDown = Action.LB,
            landscape = listOf(
                Control(
                    id = "stick_l",
                    kind = ControlKind.STICK,
                    side = StickSide.L,
                    a = "LB",
                    x = 20f,
                    y = 20f,
                    w = 34f,
                    h = 34f,
                    dz = 0.12f,
                    curve = 1.4f,
                ),
                Control(
                    id = "btn_a",
                    kind = ControlKind.BUTTON,
                    actions = listOf(Action.A, Action.X),
                    a = "RB",
                    x = 22f,
                    y = 20f,
                    w = 18f,
                    h = 18f,
                    shape = ControlShape.PILL,
                    mode = ControlMode.TURBO,
                    label = "Turbo",
                    color = "#FF6B35",
                ),
            ),
            portrait = listOf(
                Control(
                    id = "trig_rt",
                    kind = ControlKind.TRIGGER,
                    actions = listOf(Action.RT),
                    a = "RB",
                    x = 12f,
                    y = 18f,
                    w = 18f,
                    h = 44f,
                    mode = ControlMode.SLIDE_INV,
                ),
            ),
        )

        val exported = LayoutCodec.encodeSingle(original)
        val imported = LayoutCodec.decodeSingle(exported)
        assertEquals(original, imported)

        val exportedFile = LayoutCodec.encodeFile(listOf(original))
        val importedFile = LayoutCodec.decodeLayouts(exportedFile)
        assertEquals(listOf(original), importedFile)
    }

    @Test
    fun untrustedInvalidJsonIsRejected() {
        assertFailsWith<IllegalArgumentException> { LayoutCodec.decodeSingle("") }
        assertFailsWith<IllegalArgumentException> { LayoutCodec.decodeSingle("{not json") }
        assertFailsWith<IllegalArgumentException> { LayoutCodec.decodeSingle("""{"id":"x"}""") }
        assertFailsWith<IllegalArgumentException> {
            LayoutCodec.decodeFile("""{"schema":1,"layouts":[]}""")
        }
    }
}
