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
) {
    fun effectiveTouchHaptics(): TouchHaptics =
        if (!hapticsEnabled) TouchHaptics.OFF else touchHaptics
}
