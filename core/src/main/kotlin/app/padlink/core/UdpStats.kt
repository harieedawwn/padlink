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
            val parsedPort = body.substring(colon + 1).toIntOrNull() ?: return null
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

/** Checks whether IPv4 [target] lies inside [netAddr]/[prefixLen]. */
fun isInIpv4Subnet(target: ByteArray, netAddr: ByteArray, prefixLen: Int): Boolean {
    if (target.size != 4 || netAddr.size != 4 || prefixLen !in 0..32) return false
    val mask = if (prefixLen == 0) 0 else (-1 shl (32 - prefixLen))
    val t = packIpv4(target)
    val n = packIpv4(netAddr)
    return (t and mask) == (n and mask)
}

private fun packIpv4(b: ByteArray): Int =
    ((b[0].toInt() and 0xFF) shl 24) or
        ((b[1].toInt() and 0xFF) shl 16) or
        ((b[2].toInt() and 0xFF) shl 8) or
        (b[3].toInt() and 0xFF)

/**
 * Fixed-window RTT tracker storing the last [windowSize] samples without per-sample allocations.
 * Exposes median RTT, p95 RTT, and jitter (mean absolute consecutive delta).
 */
class RttTracker(private val windowSize: Int = 20) {
    private val ring = LongArray(windowSize)
    private val scratch = LongArray(windowSize)
    private var count = 0
    private var writeIdx = 0

    var medianMs: Int? = null
        private set
    var p95Ms: Int? = null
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
        p95Ms = null
        jitterMs = null
    }

    private fun recompute() {
        if (count == 0) {
            medianMs = null
            p95Ms = null
            jitterMs = null
            return
        }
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
        val idx95 = ((count * 95 + 99) / 100 - 1).coerceIn(0, count - 1)
        p95Ms = scratch[idx95].toInt()
    }
}

/**
 * One-shot per-session probe: if RTT p95 stays > 40 ms for 5 s on DSCP 0xB8 (EF),
 * probe 0x80 (CS4) for 5 s and 0 for 5 s, then keep the candidate with lowest p95.
 */
class DscpProbe {
    companion object {
        const val THRESHOLD_P95_MS = 40
        const val WINDOW_MS = 5_000L
        const val TC_EF = 0xB8
        const val TC_CS4 = 0x80
        const val TC_ZERO = 0
    }

    enum class Phase { MONITORING_EF, PROBING_CS4, PROBING_ZERO, DONE }

    data class Action(
        val trafficClass: Int,
        val finished: Boolean,
        val efP95: Int,
        val cs4P95: Int?,
        val zeroP95: Int?,
    )

    private var phase = Phase.MONITORING_EF
    private var highSinceMs = 0L
    private var probeStartMs = 0L
    private var efP95 = 0
    private var cs4P95 = Int.MAX_VALUE
    private val efTracker = RttTracker(32)
    private val cs4Tracker = RttTracker(32)
    private val zeroTracker = RttTracker(32)

    var currentTrafficClass: Int = TC_EF
        private set

    fun reset() {
        phase = Phase.MONITORING_EF
        highSinceMs = 0L
        probeStartMs = 0L
        efP95 = 0
        cs4P95 = Int.MAX_VALUE
        currentTrafficClass = TC_EF
        efTracker.reset()
        cs4Tracker.reset()
        zeroTracker.reset()
    }

    fun onSample(rttMs: Long, currentP95Ms: Int, nowMs: Long): Action? = when (phase) {
        Phase.MONITORING_EF -> {
            if (currentP95Ms > THRESHOLD_P95_MS) {
                if (highSinceMs == 0L) highSinceMs = nowMs
                efTracker.record(rttMs)
                if (nowMs - highSinceMs >= WINDOW_MS) {
                    efP95 = efTracker.p95Ms ?: currentP95Ms
                    cs4Tracker.reset()
                    probeStartMs = nowMs
                    phase = Phase.PROBING_CS4
                    currentTrafficClass = TC_CS4
                    Action(TC_CS4, finished = false, efP95 = efP95, cs4P95 = null, zeroP95 = null)
                } else null
            } else {
                highSinceMs = 0L
                efTracker.reset()
                null
            }
        }
        Phase.PROBING_CS4 -> {
            cs4Tracker.record(rttMs)
            if (nowMs - probeStartMs >= WINDOW_MS) {
                cs4P95 = cs4Tracker.p95Ms ?: Int.MAX_VALUE
                zeroTracker.reset()
                probeStartMs = nowMs
                phase = Phase.PROBING_ZERO
                currentTrafficClass = TC_ZERO
                Action(TC_ZERO, finished = false, efP95 = efP95, cs4P95 = cs4P95, zeroP95 = null)
            } else null
        }
        Phase.PROBING_ZERO -> {
            zeroTracker.record(rttMs)
            if (nowMs - probeStartMs >= WINDOW_MS) {
                val zP95 = zeroTracker.p95Ms ?: Int.MAX_VALUE
                val chosen = when {
                    zP95 < efP95 && zP95 < cs4P95 -> TC_ZERO
                    cs4P95 < efP95 -> TC_CS4
                    else -> TC_EF
                }
                currentTrafficClass = chosen
                phase = Phase.DONE
                Action(chosen, finished = true, efP95 = efP95, cs4P95 = cs4P95, zeroP95 = zP95)
            } else null
        }
        Phase.DONE -> null
    }
}

/** Fixed-capacity in-memory ring buffer for connection diagnostics (never used on input path). */
class EventLogRing(val capacity: Int = 200) {
    private val buf = arrayOfNulls<String>(capacity)
    private var writeIdx = 0
    private var count = 0

    @Synchronized
    fun add(line: String) {
        buf[writeIdx] = line
        writeIdx = (writeIdx + 1) % capacity
        if (count < capacity) count++
    }

    @Synchronized
    fun snapshot(): List<String> {
        val out = ArrayList<String>(count)
        val start = if (count < capacity) 0 else writeIdx
        for (i in 0 until count) {
            buf[(start + i) % capacity]?.let(out::add)
        }
        return out
    }

    @Synchronized
    fun clear() {
        buf.fill(null)
        writeIdx = 0
        count = 0
    }
}

/** Formats a Bluetooth address with only the last 4 hex characters for privacy. */
fun shortMac(address: String?): String {
    if (address.isNullOrBlank()) return "----"
    val clean = address.filter { it != ':' && !it.isWhitespace() }
    return if (clean.isEmpty()) "----" else "..${clean.takeLast(4).uppercase()}"
}
