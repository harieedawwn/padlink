package app.padlink.core

import kotlin.math.abs
import kotlin.math.roundToInt

/** A PadLink PC discovered via UDP BEACON broadcast. */
data class DiscoveredPc(
    val pcId: Int,
    val name: String,
    val host: String,
    val port: Int,
    val lastSeenMs: Long,
)

/** Parsed host endpoint from QR text (`padlink://<ip>:47800`) or manual input. */
data class ParsedHost(
    val host: String,
    val port: Int,
)

object QrLinkParser {
    const val SCHEME_PREFIX = "padlink://"
    const val DEFAULT_PORT = 47800

    /**
     * Parses either `padlink://<ipv4>:<port>` (QR code) or `<ipv4>` / `<ipv4>:<port>` (manual entry).
     * Returns null if malformed.
     */
    fun parse(raw: String, allowBareIp: Boolean = true): ParsedHost? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val body = when {
            trimmed.startsWith(SCHEME_PREFIX, ignoreCase = true) ->
                trimmed.substring(SCHEME_PREFIX.length).trimEnd('/')
            allowBareIp -> trimmed
            else -> return null
        }

        val colon = body.indexOf(':')
        val ipPart: String
        val portPart: Int
        if (colon >= 0) {
            if (body.indexOf(':', startIndex = colon + 1) >= 0) return null
            ipPart = body.substring(0, colon)
            val portStr = body.substring(colon + 1)
            val parsedPort = portStr.toIntOrNull() ?: return null
            if (parsedPort !in 1..65535) return null
            portPart = parsedPort
        } else {
            ipPart = body
            portPart = DEFAULT_PORT
        }

        if (!isValidIpv4(ipPart)) return null
        return ParsedHost(host = ipPart, port = portPart)
    }

    fun isValidIpv4(value: String): Boolean {
        val parts = value.split('.')
        if (parts.size != 4) return false
        for (p in parts) {
            if (p.isEmpty() || p.length > 3) return false
            if (p.length > 1 && p[0] == '0') return false
            val n = p.toIntOrNull() ?: return false
            if (n !in 0..255) return false
        }
        return true
    }
}

/**
 * Fixed-window RTT tracker storing the last [windowSize] samples without per-sample allocations.
 * Exposes median RTT and jitter (mean absolute consecutive delta).
 */
class RttTracker(private val windowSize: Int = 20) {
    private val ring = LongArray(windowSize)
    private val scratch = LongArray(windowSize)
    private var count = 0
    private var writeIdx = 0

    var medianMs: Int? = null
        private set
    var jitterMs: Int? = null
        private set

    fun record(rttMs: Long) {
        val clamped = rttMs.coerceAtLeast(0L)
        ring[writeIdx] = clamped
        writeIdx = (writeIdx + 1) % windowSize
        if (count < windowSize) count++
        recompute()
    }

    fun reset() {
        count = 0
        writeIdx = 0
        medianMs = null
        jitterMs = null
    }

    private fun recompute() {
        if (count == 0) {
            medianMs = null
            jitterMs = null
            return
        }
        // Copy in chronological order into scratch for jitter calculation.
        val start = if (count < windowSize) 0 else writeIdx
        for (i in 0 until count) {
            scratch[i] = ring[(start + i) % windowSize]
        }

        var jitterSum = 0L
        if (count >= 2) {
            for (i in 1 until count) {
                jitterSum += abs(scratch[i] - scratch[i - 1])
            }
            jitterMs = (jitterSum.toDouble() / (count - 1)).roundToInt()
        } else {
            jitterMs = 0
        }

        // Insertion sort scratch[0 until count] for median (windowSize=20 is tiny).
        for (i in 1 until count) {
            val key = scratch[i]
            var j = i - 1
            while (j >= 0 && scratch[j] > key) {
                scratch[j + 1] = scratch[j]
                j--
            }
            scratch[j + 1] = key
        }

        medianMs = if (count % 2 == 1) {
            scratch[count / 2].toInt()
        } else {
            ((scratch[count / 2 - 1] + scratch[count / 2]) / 2.0).roundToInt()
        }
    }
}
