package app.padlink.data

import kotlinx.serialization.SerialName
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
    @SerialName("expUnbufferedTouch") val advUnbufferedTouch: Boolean = false,
    @SerialName("expBleFastDispatch") val advBleFastDispatch: Boolean = false,
    @SerialName("expBle2mPhy") val advBle2mPhy: Boolean = false,
    @SerialName("expUdpFastKeepAlive") val advUdpFastKeepAlive: Boolean = false,
    @SerialName("expWifiBindSocket") val advWifiBindSocket: Boolean = false,
) {
    fun effectiveTouchHaptics(): TouchHaptics =
        if (!hapticsEnabled) TouchHaptics.OFF else touchHaptics
}
