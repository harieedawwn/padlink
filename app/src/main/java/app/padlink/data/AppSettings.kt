package app.padlink.data

import kotlinx.serialization.Serializable

@Serializable
enum class OrientationMode {
    AUTO,
    LANDSCAPE,
    PORTRAIT,
}

@Serializable
enum class TouchHaptics {
    OFF,
    LIGHT,
    STRONG,
}

@Serializable
data class AppSettings(
    val accent: String = "amber",
    val style: String = "tinted",
    val orientation: OrientationMode = OrientationMode.AUTO,
    val hapticsEnabled: Boolean = true,
    val touchHaptics: TouchHaptics = TouchHaptics.LIGHT,
    val gameRumble: Boolean = true,
    val keepConnectedInBackground: Boolean = true,
    val clientId: Int = 0,
    val lastHost: String = "",
    val savedBtAdapterName: String = "",
    val advUnbufferedTouch: Boolean = true,
    val advBleFastDispatch: Boolean = true,
    val advBle2mPhy: Boolean = true,
    val advUdpFastKeepAlive: Boolean = true,
    val advWifiBindSocket: Boolean = true,
) {
    fun effectiveTouchHaptics(): TouchHaptics =
        if (!hapticsEnabled) TouchHaptics.OFF else touchHaptics
}
