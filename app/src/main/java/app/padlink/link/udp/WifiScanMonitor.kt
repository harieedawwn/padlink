package app.padlink.link.udp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import androidx.core.content.ContextCompat
import app.padlink.link.ConnectionLog
import app.padlink.link.LatencyTestRecorder

/**
 * Passively logs Wi-Fi scan completion broadcasts so latency spikes can be matched
 * to phone scans. Never initiates a scan.
 */
internal class WifiScanMonitor(private val appContext: Context) {
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != WifiManager.SCAN_RESULTS_AVAILABLE_ACTION) return
            val updated = intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false)
            ConnectionLog.record("wifi_scan_results updated=$updated")
            LatencyTestRecorder.recordPhoneScan()
        }
    }

    @Synchronized
    fun register() {
        if (registered) return
        try {
            val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
            ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
            registered = true
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    fun unregister() {
        if (!registered) return
        registered = false
        try {
            appContext.unregisterReceiver(receiver)
        } catch (_: Throwable) {
        }
    }
}
