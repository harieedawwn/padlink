package app.padlink.link

import android.content.Context
import android.os.Build
import app.padlink.core.EventLogRing
import java.util.Calendar
import java.util.Locale

/**
 * In-memory ring buffer holding the last 200 connection diagnostic events.
 * Never called on the touch/input path; MAC addresses are redacted to the last 4 characters.
 */
object ConnectionLog {
    private val ring = EventLogRing(capacity = 200)

    fun record(event: String) {
        val cal = Calendar.getInstance()
        val stamp = String.format(
            Locale.ROOT,
            "%02d:%02d:%02d.%03d",
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
            cal.get(Calendar.SECOND),
            cal.get(Calendar.MILLISECOND),
        )
        ring.add("[$stamp] $event")
    }

    fun shortMac(address: String?): String = app.padlink.core.shortMac(address)

    fun formatReport(context: Context): String {
        val version = try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        } catch (_: Throwable) {
            ""
        }
        val header = buildString {
            appendLine("PadLink connection log")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            if (version.isNotBlank()) appendLine("App: $version")
            appendLine("---")
        }
        val lines = ring.snapshot()
        return if (lines.isEmpty()) {
            header + "<trống>"
        } else {
            header + lines.joinToString(separator = "\n")
        }
    }
}
