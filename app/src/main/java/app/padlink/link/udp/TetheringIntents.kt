package app.padlink.link.udp

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * Opens system USB tethering settings using the fallback chain from `docs/spec/network.md`.
 */
object TetheringIntents {
    private const val ACTION_TETHER_SETTINGS = "android.settings.TETHER_SETTINGS"
    private const val SETTINGS_PKG = "com.android.settings"
    private const val TETHER_CLASS = "com.android.settings.TetherSettings"

    fun open(context: Context): Boolean {
        val candidates = listOf(
            Intent(ACTION_TETHER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            Intent().apply {
                component = ComponentName(SETTINGS_PKG, TETHER_CLASS)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        for (intent in candidates) {
            try {
                context.startActivity(intent)
                return true
            } catch (_: Throwable) {
            }
        }
        return false
    }
}
