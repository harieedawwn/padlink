package app.padlink.core

/**
 * Palette of controls that can be added in the Pad Editor ("Thêm").
 * Matches design.md: two sticks, D-pad, ABXY cluster, A B X Y LB RB,
 * LT/RT tap, LT/RT slide, View, Menu, Home, L3, R3, combo button.
 */
enum class ControlTemplate(val baseId: String) {
    STICK_L("stick_l"),
    STICK_R("stick_r"),
    DPAD("dpad"),
    ABXY_CLUSTER("abxy"),
    BTN_A("a"),
    BTN_B("b"),
    BTN_X("x"),
    BTN_Y("y"),
    BTN_LB("lb"),
    BTN_RB("rb"),
    LT_TAP("lt"),
    RT_TAP("rt"),
    LT_SLIDE("lt_slide"),
    RT_SLIDE("rt_slide"),
    BTN_VIEW("view"),
    BTN_MENU("menu"),
    BTN_GUIDE("guide"),
    BTN_L3("l3"),
    BTN_R3("r3"),
    BTN_COMBO("combo");

    fun createSample(id: String = baseId): Control = when (this) {
        STICK_L -> Control(id = id, kind = ControlKind.STICK, side = StickSide.L, a = "CC", w = 40f, h = 40f)
        STICK_R -> Control(id = id, kind = ControlKind.STICK, side = StickSide.R, a = "CC", w = 36f, h = 36f)
        DPAD -> Control(id = id, kind = ControlKind.DPAD, a = "CC", w = 36f, h = 36f)
        ABXY_CLUSTER, BTN_A -> Control(id = id, kind = ControlKind.BUTTON, actions = listOf(Action.A), a = "CC", w = 18f, h = 18f, shape = ControlShape.CIRCLE)
        BTN_B -> Control(id = id, kind = ControlKind.BUTTON, actions = listOf(Action.B), a = "CC", w = 18f, h = 18f, shape = ControlShape.CIRCLE)
        BTN_X -> Control(id = id, kind = ControlKind.BUTTON, actions = listOf(Action.X), a = "CC", w = 18f, h = 18f, shape = ControlShape.CIRCLE)
        BTN_Y -> Control(id = id, kind = ControlKind.BUTTON, actions = listOf(Action.Y), a = "CC", w = 18f, h = 18f, shape = ControlShape.CIRCLE)
        BTN_LB -> Control(id = id, kind = ControlKind.BUTTON, actions = listOf(Action.LB), a = "CC", w = 24f, h = 14f, shape = ControlShape.PILL)
        BTN_RB -> Control(id = id, kind = ControlKind.BUTTON, actions = listOf(Action.RB), a = "CC", w = 24f, h = 14f, shape = ControlShape.PILL)
        LT_TAP -> Control(id = id, kind = ControlKind.TRIGGER, actions = listOf(Action.LT), a = "CC", w = 24f, h = 15f, shape = ControlShape.PILL, mode = ControlMode.TAP)
        RT_TAP -> Control(id = id, kind = ControlKind.TRIGGER, actions = listOf(Action.RT), a = "CC", w = 24f, h = 15f, shape = ControlShape.PILL, mode = ControlMode.TAP)
        LT_SLIDE -> Control(id = id, kind = ControlKind.TRIGGER, actions = listOf(Action.LT), a = "CC", w = 22f, h = 72f, shape = ControlShape.PILL, mode = ControlMode.SLIDE)
        RT_SLIDE -> Control(id = id, kind = ControlKind.TRIGGER, actions = listOf(Action.RT), a = "CC", w = 22f, h = 72f, shape = ControlShape.PILL, mode = ControlMode.SLIDE)
        BTN_VIEW -> Control(id = id, kind = ControlKind.BUTTON, actions = listOf(Action.VIEW), a = "CC", w = 12f, h = 12f, shape = ControlShape.CIRCLE)
        BTN_MENU -> Control(id = id, kind = ControlKind.BUTTON, actions = listOf(Action.MENU), a = "CC", w = 12f, h = 12f, shape = ControlShape.CIRCLE)
        BTN_GUIDE -> Control(id = id, kind = ControlKind.BUTTON, actions = listOf(Action.GUIDE), a = "CC", w = 12f, h = 12f, shape = ControlShape.CIRCLE)
        BTN_L3 -> Control(id = id, kind = ControlKind.BUTTON, actions = listOf(Action.L3), a = "CC", w = 14f, h = 14f, shape = ControlShape.CIRCLE)
        BTN_R3 -> Control(id = id, kind = ControlKind.BUTTON, actions = listOf(Action.R3), a = "CC", w = 14f, h = 14f, shape = ControlShape.CIRCLE)
        BTN_COMBO -> Control(id = id, kind = ControlKind.BUTTON, actions = listOf(Action.A, Action.B), a = "CC", w = 24f, h = 16f, shape = ControlShape.PILL)
    }
}
