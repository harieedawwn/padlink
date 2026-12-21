package app.padlink.link

import app.padlink.core.PercentileSummary
import app.padlink.core.SampleBuffer
import app.padlink.core.wrappingU16Delta
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

data class LatencyTestSnapshot(
    val transportMode: LinkMode,
    val touchAge: PercentileSummary,
    val maxTouchPauseMs: Int,
    val rtt: PercentileSummary,
    val avgLossPermille: Int,
    val gapsOver30Ms: Int,
    val phoneScans: Int,
    val pcScans: Int,
    val gapsInScan: Int,
    val bleConfirm: PercentileSummary,
    val blePhy: String,
    val hasPcStats: Boolean,
)

/**
 * Zero-allocation during capture: records latency samples for the 60-second Settings test.
 * All sorting and percentile computation happens once when [finish] is called.
 */
object LatencyTestRecorder {
    private val active = AtomicBoolean(false)
    private val modeRef = AtomicReference(LinkMode.NONE)
    private val touchAgeBuf = SampleBuffer(16_384)
    private val rttBuf = SampleBuffer(4_096)
    private val bleConfirmBuf = SampleBuffer(16_384)

    private val maxTouchPause = AtomicInteger(0)
    private val phoneScans = AtomicInteger(0)
    private val lossSum = AtomicInteger(0)
    private val lossCount = AtomicInteger(0)

    private val statsLock = Any()
    private var hasStatsBase = false
    private var baseGaps = 0
    private var basePcScans = 0
    private var baseGapsInScan = 0
    private var lastGaps = 0
    private var lastPcScans = 0
    private var lastGapsInScan = 0

    fun isActive(): Boolean = active.get()

    fun start(mode: LinkMode) {
        touchAgeBuf.reset()
        rttBuf.reset()
        bleConfirmBuf.reset()
        maxTouchPause.set(0)
        phoneScans.set(0)
        lossSum.set(0)
        lossCount.set(0)
        synchronized(statsLock) {
            hasStatsBase = false
            baseGaps = 0
            basePcScans = 0
            baseGapsInScan = 0
            lastGaps = 0
            lastPcScans = 0
            lastGapsInScan = 0
        }
        modeRef.set(mode)
        active.set(true)
    }

    fun cancel() {
        active.set(false)
    }

    fun recordTouchAge(ageMs: Long) {
        if (!active.get()) return
        touchAgeBuf.record(ageMs.coerceIn(0L, 60_000L).toInt())
    }

    fun recordTouchPause(pauseMs: Long) {
        if (!active.get()) return
        val v = pauseMs.coerceIn(0L, 60_000L).toInt()
        while (true) {
            val cur = maxTouchPause.get()
            if (v <= cur || maxTouchPause.compareAndSet(cur, v)) break
        }
    }

    fun recordRtt(rttMs: Long) {
        if (!active.get()) return
        rttBuf.record(rttMs.coerceIn(0L, 60_000L).toInt())
    }

    fun recordLossPermille(lossPermille: Int) {
        if (!active.get()) return
        lossSum.addAndGet(lossPermille.coerceIn(0, 1000))
        lossCount.incrementAndGet()
    }

    fun recordPhoneScan() {
        if (!active.get()) return
        phoneScans.incrementAndGet()
    }

    fun recordPcStats(gapsOver30Ms: Int, pcScans: Int, gapsInScan: Int) {
        if (!active.get()) return
        synchronized(statsLock) {
            if (!hasStatsBase) {
                hasStatsBase = true
                baseGaps = gapsOver30Ms
                basePcScans = pcScans
                baseGapsInScan = gapsInScan
            }
            lastGaps = gapsOver30Ms
            lastPcScans = pcScans
            lastGapsInScan = gapsInScan
        }
    }

    fun recordBleConfirm(confirmMs: Long) {
        if (!active.get()) return
        bleConfirmBuf.record(confirmMs.coerceIn(0L, 60_000L).toInt())
    }

    fun finish(blePhy: String): LatencyTestSnapshot {
        active.set(false)
        val lc = lossCount.get()
        val avgLoss = if (lc > 0) lossSum.get() / lc else 0
        val (hasStats, gaps, pcSc, gapsScan) = synchronized(statsLock) {
            if (!hasStatsBase) {
                Quad(false, 0, 0, 0)
            } else {
                Quad(
                    true,
                    wrappingU16Delta(baseGaps, lastGaps),
                    wrappingU16Delta(basePcScans, lastPcScans),
                    wrappingU16Delta(baseGapsInScan, lastGapsInScan),
                )
            }
        }
        return LatencyTestSnapshot(
            transportMode = modeRef.get(),
            touchAge = touchAgeBuf.summarize(),
            maxTouchPauseMs = maxTouchPause.get(),
            rtt = rttBuf.summarize(),
            avgLossPermille = avgLoss,
            gapsOver30Ms = gaps,
            phoneScans = phoneScans.get(),
            pcScans = pcSc,
            gapsInScan = gapsScan,
            bleConfirm = bleConfirmBuf.summarize(),
            blePhy = blePhy,
            hasPcStats = hasStats,
        )
    }

    private data class Quad(val a: Boolean, val b: Int, val c: Int, val d: Int)
}
