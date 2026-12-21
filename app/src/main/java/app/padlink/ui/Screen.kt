package app.padlink.ui

import androidx.compose.runtime.saveable.Saver

sealed class Screen {
    data object Home : Screen()
    data class Play(val id: String) : Screen()
    data class Edit(val id: String) : Screen()
    data object Settings : Screen()
    data object TouchTest : Screen()
    data object LatencyTest : Screen()

    companion object {
        val Saver: Saver<Screen, List<String>> = Saver(
            save = { screen ->
                when (screen) {
                    is Home -> listOf("home")
                    is Play -> listOf("play", screen.id)
                    is Edit -> listOf("edit", screen.id)
                    is Settings -> listOf("settings")
                    is TouchTest -> listOf("touch_test")
                    is LatencyTest -> listOf("latency_test")
                }
            },
            restore = { saved ->
                when (saved.firstOrNull()) {
                    "play" -> saved.getOrNull(1)?.let { Play(it) } ?: Home
                    "edit" -> saved.getOrNull(1)?.let { Edit(it) } ?: Home
                    "settings" -> Settings
                    "touch_test" -> TouchTest
                    "latency_test" -> LatencyTest
                    else -> Home
                }
            },
        )
    }
}
