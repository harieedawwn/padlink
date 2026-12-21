package app.padlink.link

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import app.padlink.MainActivity
import app.padlink.R
import app.padlink.core.LinkStatus
import app.padlink.link.ble.BlePermissions
import app.padlink.link.udp.UdpConstants
import app.padlink.link.udp.UdpMode
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Foreground service (type connectedDevice) keeping the active transport (BLE or UDP)
 * and ReportPump alive across rotation and backgrounding.
 */
class LinkService : LifecycleService() {
    companion object {
        const val ACTION_START_BLE = "app.padlink.action.START_BLE"
        const val ACTION_START_UDP = "app.padlink.action.START_UDP"
        const val ACTION_CONNECT_UDP = "app.padlink.action.CONNECT_UDP"
        const val ACTION_DISCONNECT = "app.padlink.action.DISCONNECT"

        const val EXTRA_UDP_MODE = "udp_mode"
        const val EXTRA_UDP_HOST = "udp_host"
        const val EXTRA_UDP_PORT = "udp_port"
        const val EXTRA_UDP_NAME = "udp_name"

        private const val CHANNEL_ID = "padlink_link"
        private const val NOTIFICATION_ID = 1001
    }

    private var inForeground = false

    override fun onCreate() {
        super.onCreate()
        LinkController.ensureInitialized(applicationContext)
        createChannel()
        lifecycleScope.launch {
            LinkController.status.collectLatest { status ->
                if (inForeground) {
                    val mgr = getSystemService(NotificationManager::class.java)
                    mgr?.notify(NOTIFICATION_ID, buildNotification(status))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START_BLE -> {
                promoteToForeground(LinkController.status.value)
                if (BlePermissions.hasAll(this)) {
                    LinkController.attachBleToPump()
                    LinkController.ble.start()
                } else {
                    demoteForeground()
                    stopSelf()
                }
            }
            ACTION_START_UDP -> {
                val mode = parseUdpMode(intent.getStringExtra(EXTRA_UDP_MODE))
                promoteToForeground(LinkController.status.value)
                LinkController.attachUdpToPump(mode)
                LinkController.udp.startDiscovery(mode)
            }
            ACTION_CONNECT_UDP -> {
                val mode = parseUdpMode(intent.getStringExtra(EXTRA_UDP_MODE))
                val host = intent.getStringExtra(EXTRA_UDP_HOST).orEmpty()
                val port = intent.getIntExtra(EXTRA_UDP_PORT, UdpConstants.PC_PORT)
                val name = intent.getStringExtra(EXTRA_UDP_NAME).orEmpty()
                promoteToForeground(LinkController.status.value)
                if (host.isNotBlank()) {
                    LinkController.attachUdpToPump(mode)
                    LinkController.udp.connectTo(host, port, name, mode)
                } else {
                    demoteForeground()
                    stopSelf()
                }
            }
            ACTION_DISCONNECT -> {
                LinkController.pump.submitNeutral()
                LinkController.haptics.cancelRumble()
                LinkController.stopAllTransports()
                demoteForeground()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        LinkController.shutdownAll()
        super.onDestroy()
    }

    private fun parseUdpMode(raw: String?): UdpMode =
        if (raw == UdpMode.USB.name) UdpMode.USB else UdpMode.WIFI

    private fun promoteToForeground(status: LinkStatus) {
        val notification = buildNotification(status)
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
            inForeground = true
        } catch (_: Throwable) {
            inForeground = false
            stopSelf()
        }
    }

    private fun demoteForeground() {
        if (!inForeground) return
        inForeground = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun createChannel() {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
        }
        mgr.createNotificationChannel(channel)
    }

    private fun buildNotification(status: LinkStatus): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val disconnectIntent = Intent(this, LinkService::class.java).apply {
            action = ACTION_DISCONNECT
        }
        val disconnectPi = PendingIntent.getService(
            this,
            1,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val text = when (status) {
            is LinkStatus.Waiting -> {
                val mode = LinkController.mode.value
                if (mode == LinkMode.WIFI || mode == LinkMode.USB) {
                    getString(R.string.udp_searching)
                } else {
                    getString(R.string.notification_waiting)
                }
            }
            is LinkStatus.Connecting -> getString(R.string.notification_connecting)
            is LinkStatus.Connected -> getString(R.string.notification_connected, status.name)
            is LinkStatus.Error -> status.reason
            is LinkStatus.Idle -> getString(R.string.notification_idle)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(contentPi)
            .addAction(0, getString(R.string.notification_disconnect), disconnectPi)
            .build()
    }
}
