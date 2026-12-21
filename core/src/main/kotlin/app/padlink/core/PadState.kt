package app.padlink.core

/** XInput button bitmask constants. */
object Btn {
    const val UP = 0x0001
    const val DOWN = 0x0002
    const val LEFT = 0x0004
    const val RIGHT = 0x0008
    const val MENU = 0x0010
    const val VIEW = 0x0020
    const val L3 = 0x0040
    const val R3 = 0x0080
    const val LB = 0x0100
    const val RB = 0x0200
    const val GUIDE = 0x0400
    const val A = 0x1000
    const val B = 0x2000
    const val X = 0x4000
    const val Y = 0x8000
}

/**
 * Mutable, reusable gamepad state.
 * Triggers: 0..1. Sticks: -1..1 with +y = UP.
 */
class PadState(
    var buttons: Int = 0,
    var lt: Float = 0f,
    var rt: Float = 0f,
    var lx: Float = 0f,
    var ly: Float = 0f,
    var rx: Float = 0f,
    var ry: Float = 0f,
) {
    fun copyFrom(other: PadState) {
        buttons = other.buttons
        lt = other.lt
        rt = other.rt
        lx = other.lx
        ly = other.ly
        rx = other.rx
        ry = other.ry
    }

    fun reset() {
        buttons = 0
        lt = 0f
        rt = 0f
        lx = 0f
        ly = 0f
        rx = 0f
        ry = 0f
    }

    fun isNeutral(): Boolean =
        buttons == 0 && lt == 0f && rt == 0f && lx == 0f && ly == 0f && rx == 0f && ry == 0f

    fun contentEquals(other: PadState): Boolean =
        buttons == other.buttons &&
            lt == other.lt &&
            rt == other.rt &&
            lx == other.lx &&
            ly == other.ly &&
            rx == other.rx &&
            ry == other.ry

    fun isPressed(bit: Int): Boolean = (buttons and bit) != 0
}
