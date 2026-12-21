package app.padlink.link.udp

enum class UdpMode {
    WIFI,
    USB,
}

object UdpConstants {
    const val PC_PORT = 47800
    const val PHONE_PORT = 47801
    const val TRAFFIC_CLASS_EF = 0xB8
    const val TRAFFIC_CLASS_DEFAULT = 0

    const val HELLO_INTERVAL_MS = 300L
    const val FEEDBACK_TIMEOUT_MS = 3000L
    const val BEACON_TTL_MS = 4000L
    const val NO_BEACON_FALLBACK_MS = 4000L
    const val STATUS_UPDATE_MIN_MS = 250L
    const val RTT_LOG_INTERVAL_MS = 5000L

    const val WELCOME_OK = 0
    const val WELCOME_FULL = 1
    const val WELCOME_DRIVER_MISSING = 2
    const val WELCOME_DRIVER_ERROR = 3

    const val RECV_BUFFER_SIZE = 256
    const val RECV_TIMEOUT_IDLE_MS = 50
    const val RECV_TIMEOUT_CONNECTED_MS = 25
}
