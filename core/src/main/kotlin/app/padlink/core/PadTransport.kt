package app.padlink.core

import kotlinx.coroutines.flow.StateFlow

sealed class LinkStatus {
    data object Idle : LinkStatus()
    data object Waiting : LinkStatus()
    data object Connecting : LinkStatus()
    data class Connected(val name: String, val rttMs: Int? = null) : LinkStatus()
    data class Error(val reason: String) : LinkStatus()
}

data class LinkMetrics(
    val rttMedianMs: Int? = null,
    val rttP95Ms: Int? = null,
    val jitterMs: Int? = null,
    val packetsPerSec: Int = 0,
    val lossPermille: Int? = null,
    val maxGapMs: Int? = null,
)

interface PadTransport {
    val status: StateFlow<LinkStatus>
    fun start()
    fun stop()
    fun send(s: PadState): Boolean
    var onRumble: (strong: Float, weak: Float) -> Unit
}
