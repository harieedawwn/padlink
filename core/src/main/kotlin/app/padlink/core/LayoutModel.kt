package app.padlink.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class Action(val btnBit: Int) {
    A(Btn.A),
    B(Btn.B),
    X(Btn.X),
    Y(Btn.Y),
    LB(Btn.LB),
    RB(Btn.RB),
    LT(0),
    RT(0),
    L3(Btn.L3),
    R3(Btn.R3),
    VIEW(Btn.VIEW),
    MENU(Btn.MENU),
    GUIDE(Btn.GUIDE),
    UP(Btn.UP),
    DOWN(Btn.DOWN),
    LEFT(Btn.LEFT),
    RIGHT(Btn.RIGHT);

    val isTrigger: Boolean get() = this == LT || this == RT
}

@Serializable
enum class ControlKind {
    @SerialName("button") BUTTON,
    @SerialName("dpad") DPAD,
    @SerialName("stick") STICK,
    @SerialName("trigger") TRIGGER,
}

@Serializable
enum class ControlShape {
    @SerialName("circle") CIRCLE,
    @SerialName("pill") PILL,
    @SerialName("square") SQUARE,
}

@Serializable
enum class ControlMode {
    @SerialName("hold") HOLD,
    @SerialName("toggle") TOGGLE,
    @SerialName("turbo") TURBO,
    @SerialName("tap") TAP,
    @SerialName("slide") SLIDE,
    @SerialName("slideInv") SLIDE_INV,
}

@Serializable
enum class StickSide {
    L,
    R,
}

@Serializable
enum class LabelStyle {
    @SerialName("xbox") XBOX,
    @SerialName("ps") PS,
}

@Serializable
data class LayoutTheme(
    val accent: String = "amber",
    val style: String = "tinted",
    val perAbxy: Boolean = false,
)

@Serializable
data class Control(
    val id: String,
    val kind: ControlKind,
    val actions: List<Action>? = null,
    val side: StickSide? = null,
    val a: String = "CC",
    val x: Float = 0f,
    val y: Float = 0f,
    val w: Float = 18f,
    val h: Float = 18f,
    val shape: ControlShape? = null,
    val label: String? = null,
    val color: String? = null,
    val mode: ControlMode? = null,
    val dz: Float? = null,
    val curve: Float? = null,
) {
    fun effectiveShape(): ControlShape = shape ?: ControlShape.CIRCLE

    fun effectiveMode(): ControlMode = when (kind) {
        ControlKind.TRIGGER -> when (mode) {
            ControlMode.TAP, ControlMode.SLIDE, ControlMode.SLIDE_INV -> mode
            else -> ControlMode.TAP
        }
        ControlKind.BUTTON -> when (mode) {
            ControlMode.HOLD, ControlMode.TOGGLE, ControlMode.TURBO -> mode
            else -> ControlMode.HOLD
        }
        else -> ControlMode.HOLD
    }

    fun effectiveDeadZone(): Float = (dz ?: 0.08f).coerceIn(0f, 0.5f)
    fun effectiveCurve(): Float = (curve ?: 1.0f).coerceIn(0.5f, 2.5f)
}

@Serializable
data class Layout(
    val id: String,
    val name: String,
    val landscape: List<Control> = emptyList(),
    val portrait: List<Control> = emptyList(),
    val theme: LayoutTheme? = null,
    val labels: LabelStyle = LabelStyle.XBOX,
    val opacity: Float = 0.85f,
    val floatingSticks: Boolean = false,
    val volUp: Action? = null,
    val volDown: Action? = null,
    val stickCompL: Float = 0f,
    val stickCompR: Float = 0f,
) {
    fun effectiveStickComp(side: StickSide?): Float =
        (if (side == StickSide.R) stickCompR else stickCompL).coerceIn(0f, MAX_STICK_COMP)

    companion object {
        const val MAX_STICK_COMP = 0.30f
    }
}

@Serializable
data class LayoutFile(
    val schema: Int = 1,
    val layouts: List<Layout> = emptyList(),
)
