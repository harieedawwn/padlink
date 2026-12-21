package app.padlink.ui.settings

import android.content.Context
import android.os.Build
import app.padlink.R
import app.padlink.core.DelayCause
import app.padlink.core.diagnoseLargestDelay
import app.padlink.data.AppSettings
import app.padlink.link.LatencyTestSnapshot
import app.padlink.link.LinkMode
import java.util.Locale

internal data class LatencyTestReport(
    val diagnosisLine: String,
    val metricLines: List<String>,
    val switchesLine: String,
    val disclaimerLine: String,
    val clipboardText: String,
)

internal fun buildLatencyTestReport(
    context: Context,
    snapshot: LatencyTestSnapshot,
    settings: AppSettings,
): LatencyTestReport {
    val isBle = snapshot.transportMode == LinkMode.BLE
    val transportName = when (snapshot.transportMode) {
        LinkMode.BLE -> context.getString(R.string.connect_ble_title)
        LinkMode.WIFI -> context.getString(R.string.connect_wifi_title)
        LinkMode.USB -> context.getString(R.string.connect_usb_title)
        LinkMode.NONE -> context.getString(R.string.status_idle)
    }

    val diag = diagnoseLargestDelay(
        isBle = isBle,
        touchAge = snapshot.touchAge,
        maxTouchPauseMs = snapshot.maxTouchPauseMs,
        rtt = snapshot.rtt,
        bleConfirm = snapshot.bleConfirm,
        gapsOver30Ms = snapshot.gapsOver30Ms,
        gapsInScan = snapshot.gapsInScan,
        phoneScans = snapshot.phoneScans,
    )
    val diagnosisLine = when (diag.cause) {
        DelayCause.PC_WIFI_SCAN -> context.getString(R.string.latency_diag_pc_scan, diag.metricValue)
        DelayCause.PHONE_WIFI_SCAN -> context.getString(R.string.latency_diag_phone_scan, diag.metricValue)
        DelayCause.NETWORK_RTT -> context.getString(R.string.latency_diag_net_rtt, transportName, diag.metricValue)
        DelayCause.BLE_CONFIRM -> context.getString(R.string.latency_diag_ble_confirm, diag.metricValue)
        DelayCause.TOUCH_PAUSE -> context.getString(R.string.latency_diag_touch_pause, diag.metricValue)
        DelayCause.TOUCH_AGE -> context.getString(R.string.latency_diag_touch_age, diag.metricValue)
        DelayCause.NONE -> context.getString(R.string.latency_diag_none)
    }

    val lines = ArrayList<String>(6)
    lines.add(
        context.getString(
            R.string.latency_line_touch_age,
            snapshot.touchAge.medianMs,
            snapshot.touchAge.p95Ms,
            snapshot.touchAge.p99Ms,
        ),
    )
    lines.add(context.getString(R.string.latency_line_touch_pause, snapshot.maxTouchPauseMs))

    if (isBle) {
        lines.add(
            context.getString(
                R.string.latency_line_ble_confirm,
                snapshot.bleConfirm.medianMs,
                snapshot.bleConfirm.p95Ms,
                snapshot.bleConfirm.p99Ms,
            ),
        )
        val phy = snapshot.blePhy.ifBlank { context.getString(R.string.latency_phy_unknown) }
        lines.add(context.getString(R.string.latency_line_ble_phy, phy))
    } else if (snapshot.transportMode == LinkMode.WIFI || snapshot.transportMode == LinkMode.USB) {
        lines.add(
            context.getString(
                R.string.latency_line_rtt,
                snapshot.rtt.medianMs,
                snapshot.rtt.p95Ms,
                snapshot.rtt.p99Ms,
            ),
        )
        val lossPct = snapshot.avgLossPermille / 10.0
        val lossText = String.format(Locale.forLanguageTag("vi-VN"), "%.1f%%", lossPct)
        lines.add(context.getString(R.string.latency_line_loss_gaps, lossText, snapshot.gapsOver30Ms))
        lines.add(
            context.getString(
                R.string.latency_line_scans,
                snapshot.phoneScans,
                snapshot.pcScans,
                snapshot.gapsInScan,
            ),
        )
        if (!snapshot.hasPcStats) {
            lines.add(context.getString(R.string.latency_line_pc_stats_missing))
        }
    }

    val onLabel = context.getString(R.string.switch_on)
    val offLabel = context.getString(R.string.switch_off)
    fun flag(code: String, enabled: Boolean) = "$code ${if (enabled) onLabel else offLabel}"
    val switchesSummary = listOf(
        flag("A4", settings.advUnbufferedTouch),
        flag("B1+B2", settings.advBleFastDispatch),
        flag("B3", settings.advBle2mPhy),
        flag("C1", settings.advUdpFastKeepAlive),
        flag("C2", settings.advWifiBindSocket),
    ).joinToString(" · ")
    val switchesLine = context.getString(R.string.latency_switches_prefix, switchesSummary)
    val disclaimerLine = context.getString(R.string.latency_test_disclaimer)

    val clipboardText = buildString {
        appendLine("PadLink · ${context.getString(R.string.latency_test_title)} ($transportName)")
        appendLine("${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine(diagnosisLine)
        for (l in lines) appendLine(l)
        appendLine(switchesLine)
        append(disclaimerLine)
    }

    return LatencyTestReport(
        diagnosisLine = diagnosisLine,
        metricLines = lines,
        switchesLine = switchesLine,
        disclaimerLine = disclaimerLine,
        clipboardText = clipboardText,
    )
}
