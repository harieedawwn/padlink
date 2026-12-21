package app.padlink.link.udp

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import app.padlink.core.isInIpv4Subnet
import app.padlink.link.ConnectionLog
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Manages MulticastLock (while searching for PC beacons) and Wi-Fi latency locks
 * when the target PC address is inside a Wi-Fi interface subnet (skipped on USB tethering).
 */
class UdpLocks(private val appContext: Context) {
    private val wifiManager =
        appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private var multicastLock: WifiManager.MulticastLock? = null
    private var lowLatencyLock: WifiManager.WifiLock? = null
    private var highPerfLock: WifiManager.WifiLock? = null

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
    fun acquireLowLatencyIfWifi(isWifiMode: Boolean, targetAddr: InetAddress?) {
        if (!isWifiMode) {
            releaseWifi()
            ConnectionLog.record("udp_locks mode=USB wifiLock=skipped")
            return
        }
        val onWifi = isPcOnWifiSubnet(targetAddr)
        if (!onWifi) {
            releaseWifi()
            ConnectionLog.record("udp_locks mode=WIFI onWifiSubnet=false wifiLock=skipped")
            return
        }
        try {
            val ll = lowLatencyLock ?: wifiManager
                ?.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "padlink:lowlatency")
                ?.apply { setReferenceCounted(false) }
                ?.also { lowLatencyLock = it }
            if (ll != null && !ll.isHeld) {
                ll.acquire()
            }
        } catch (_: Throwable) {
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                @Suppress("DEPRECATION")
                val hp = highPerfLock ?: wifiManager
                    ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "padlink:highperf")
                    ?.apply { setReferenceCounted(false) }
                    ?.also { highPerfLock = it }
                if (hp != null && !hp.isHeld) {
                    hp.acquire()
                }
            } catch (_: Throwable) {
            }
        }
        // Note: Android public SDK has no WifiManager.isWifiLowLatencyModeSupported() method.
        ConnectionLog.record(
            "udp_locks mode=WIFI onWifiSubnet=true lowLatency=${lowLatencyLock?.isHeld == true} " +
                "highPerf=${highPerfLock?.isHeld == true} api=${Build.VERSION.SDK_INT} lowLatencyQuery=no_public_api",
        )
    }

    @Synchronized
    fun releaseWifi() {
        try {
            val ll = lowLatencyLock
            if (ll != null && ll.isHeld) ll.release()
        } catch (_: Throwable) {
        }
        try {
            val hp = highPerfLock
            if (hp != null && hp.isHeld) hp.release()
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    fun releaseAll() {
        releaseMulticast()
        releaseWifi()
    }

    /**
     * Checks all networks (not just activeNetwork) so Wi-Fi LAN without internet still qualifies
     * when Android routes default traffic over mobile data.
     */
    @Suppress("DEPRECATION")
    fun isPcOnWifiSubnet(targetAddr: InetAddress?): Boolean {
        val targetV4 = targetAddr as? Inet4Address ?: return false
        val cm = connectivityManager ?: return false
        return try {
            val networks = cm.allNetworks
            for (net in networks) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
                val lp = cm.getLinkProperties(net) ?: continue
                for (la in lp.linkAddresses) {
                    val addr = la.address as? Inet4Address ?: continue
                    if (isInIpv4Subnet(targetV4.address, addr.address, la.prefixLength)) {
                        return true
                    }
                }
            }
            false
        } catch (_: Throwable) {
            false
        }
    }
}
