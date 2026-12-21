package app.padlink.link.udp

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager

/**
 * Manages MulticastLock (while searching for PC beacons) and WIFI_MODE_FULL_LOW_LATENCY
 * WifiLock (while linked over Wi-Fi; skipped on USB tethering).
 */
class UdpLocks(private val appContext: Context) {
    private val wifiManager =
        appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private var multicastLock: WifiManager.MulticastLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    @Synchronized
    fun acquireMulticast() {
        try {
            val lock = multicastLock ?: wifiManager
                ?.createMulticastLock("padlink:discovery")
                ?.apply { setReferenceCounted(false) }
                ?.also { multicastLock = it }
            if (lock != null && !lock.isHeld) {
                lock.acquire()
            }
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    fun releaseMulticast() {
        try {
            val lock = multicastLock
            if (lock != null && lock.isHeld) {
                lock.release()
            }
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    fun acquireLowLatencyIfWifi(isWifiMode: Boolean) {
        if (!isWifiMode || !isOnWifi()) {
            releaseWifi()
            return
        }
        try {
            val lock = wifiLock ?: wifiManager
                ?.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "padlink:lowlatency")
                ?.apply { setReferenceCounted(false) }
                ?.also { wifiLock = it }
            if (lock != null && !lock.isHeld) {
                lock.acquire()
            }
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    fun releaseWifi() {
        try {
            val lock = wifiLock
            if (lock != null && lock.isHeld) {
                lock.release()
            }
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    fun releaseAll() {
        releaseMulticast()
        releaseWifi()
    }

    private fun isOnWifi(): Boolean {
        val cm = connectivityManager ?: return false
        return try {
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        } catch (_: Throwable) {
            false
        }
    }
}
