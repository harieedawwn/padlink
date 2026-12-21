package app.padlink.core

import kotlin.math.roundToInt

/** Summary of millisecond latency samples computed outside the input path. */
data class PercentileSummary(
    val count: Int = 0,
    val medianMs: Int = 0,
    val p95Ms: Int = 0,
    val p99Ms: Int = 0,
    val maxMs: Int = 0,
)

/**
 * Fixed-capacity ring buffer of millisecond samples with zero allocation on [record].
 * Summary computation copies and sorts outside the input path.
 */
class SampleBuffer(private val capacity: Int = 16_384) {
    private val ring = IntArray(capacity)
    private var writeIdx = 0
    private var count = 0

    @Synchronized
    fun record(valueMs: Int) {
        ring[writeIdx] = valueMs.coerceAtLeast(0)
        writeIdx = (writeIdx + 1) % capacity
        if (count < capacity) count++
    }

    @Synchronized
    fun reset() {
        writeIdx = 0
        count = 0
    }

    @Synchronized
    fun size(): Int = count

    fun summarize(): PercentileSummary {
        val copy: IntArray
        synchronized(this) {
            if (count == 0) return PercentileSummary()
            copy = IntArray(count)
            val start = if (count < capacity) 0 else writeIdx
            for (i in 0 until count) {
                copy[i] = ring[(start + i) % capacity]
            }
        }
        return summarizeIntArray(copy)
    }

    companion object {
        fun summarizeIntArray(sortedOrUnsorted: IntArray): PercentileSummary {
            val n = sortedOrUnsorted.size
            if (n == 0) return PercentileSummary()
            sortedOrUnsorted.sort()
            val med = if (n % 2 == 1) {
                sortedOrUnsorted[n / 2]
            } else {
                ((sortedOrUnsorted[n / 2 - 1] + sortedOrUnsorted[n / 2]) / 2.0).roundToInt()
            }
            val p95 = sortedOrUnsorted[((n * 95 + 99) / 100 - 1).coerceIn(0, n - 1)]
            val p99 = sortedOrUnsorted[((n * 99 + 99) / 100 - 1).coerceIn(0, n - 1)]
            return PercentileSummary(
                count = n,
                medianMs = med,
                p95Ms = p95,
                p99Ms = p99,
                maxMs = sortedOrUnsorted[n - 1],
            )
        }
    }
}

/** Wrapping 16-bit unsigned difference for cumulative PC STATS counters. */
fun wrappingU16Delta(start: Int, end: Int): Int = (end - start) and 0xFFFF

enum class DelayCause {
    NONE,
    PC_WIFI_SCAN,
    PHONE_WIFI_SCAN,
    NETWORK_RTT,
    BLE_CONFIRM,
    TOUCH_PAUSE,
    TOUCH_AGE,
}

data class LargestDelayDiagnosis(
    val cause: DelayCause,
    val metricValue: Int,
)

/**
 * Identifies the single largest delay contributor from a 60-second latency test.
 */
fun diagnoseLargestDelay(
    isBle: Boolean,
    touchAge: PercentileSummary,
    maxTouchPauseMs: Int,
    rtt: PercentileSummary,
    bleConfirm: PercentileSummary,
    gapsOver30Ms: Int,
    gapsInScan: Int,
    phoneScans: Int,
): LargestDelayDiagnosis {
    if (!isBle && gapsInScan > 0 && gapsInScan * 2 >= gapsOver30Ms.coerceAtLeast(1)) {
        return LargestDelayDiagnosis(DelayCause.PC_WIFI_SCAN, gapsInScan)
    }
    var bestCause = DelayCause.NONE
    var bestMs = 0

    if (!isBle && rtt.count > 0 && rtt.p99Ms > bestMs) {
        bestMs = rtt.p99Ms
        bestCause = DelayCause.NETWORK_RTT
    }
    if (isBle && bleConfirm.count > 0 && bleConfirm.p99Ms > bestMs) {
        bestMs = bleConfirm.p99Ms
        bestCause = DelayCause.BLE_CONFIRM
    }
    if (maxTouchPauseMs > bestMs) {
        bestMs = maxTouchPauseMs
        bestCause = DelayCause.TOUCH_PAUSE
    }
    if (touchAge.count > 0 && touchAge.p99Ms > bestMs) {
        bestMs = touchAge.p99Ms
        bestCause = DelayCause.TOUCH_AGE
    }
    if (!isBle && bestCause == DelayCause.NETWORK_RTT && phoneScans > 0 && bestMs >= 40 && gapsInScan == 0) {
        return LargestDelayDiagnosis(DelayCause.PHONE_WIFI_SCAN, phoneScans)
    }
    return if (bestMs <= 0) LargestDelayDiagnosis(DelayCause.NONE, 0)
    else LargestDelayDiagnosis(bestCause, bestMs)
}
