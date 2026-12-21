package app.padlink.ui.common

import android.content.Context
import android.provider.Settings

fun Context.isReduceMotionEnabled(): Boolean = try {
    Settings.Global.getFloat(
        contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f
} catch (_: Throwable) {
    false
}
