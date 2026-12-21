package app.padlink

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.padlink.data.AppStorage
import app.padlink.data.LayoutImportTooLargeException
import app.padlink.data.LayoutListOps
import app.padlink.data.LayoutShareHelper
import app.padlink.data.OrientationMode

internal fun Context.importLayoutFromUri(storage: AppStorage, uri: Uri): String = try {
    val raw = LayoutShareHelper.readUntrustedUri(contentResolver, uri)
    val (next, added) = LayoutListOps.importFromJson(storage.layouts.value, raw)
    storage.updateLayouts(next)
    getString(R.string.home_import_success, added)
} catch (_: LayoutImportTooLargeException) {
    getString(R.string.home_import_too_large)
} catch (_: Exception) {
    getString(R.string.home_import_error)
}

internal fun Activity.applyOrientation(mode: OrientationMode) {
    requestedOrientation = when (mode) {
        OrientationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        OrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        OrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
    }
}

internal fun Activity.applyCutoutMode() {
    val lp = window.attributes
    lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    } else {
        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }
    window.attributes = lp
}

internal fun Activity.applyImmersiveMode() {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    controller.systemBarsBehavior =
        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    controller.hide(WindowInsetsCompat.Type.systemBars())
}
