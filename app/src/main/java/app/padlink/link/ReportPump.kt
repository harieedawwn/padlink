package app.padlink.link

import android.os.Process
import android.os.SystemClock
import app.padlink.core.PadState
import app.padlink.core.PadTransport
import app.padlink.core.ReportPumpLogic
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/**
 * Direct zero-allocation sink for PadView/KeyBindings to push controller state
 * without touching Compose state.
 */
interface PadStateSink {
    fun submit(state: PadState, fingerDown: Boolean = false, touchEventUptimeMs: Long = 0L)
    fun submitNeutral()
}

/**
 * Single URGENT_DISPLAY thread pumping the latest PadState to the active PadTransport.
 * Zero allocations on [submit] and steady-state sends.
 */
class ReportPump : PadStateSink {
    private val lock = ReentrantLock()
    private val wakeCondition = lock.newCondition()
    private val neutral = PadState()
    private val workerSendBuf = PadState()

    private val logic = ReportPumpLogic(
        minGapMs = ReportPumpLogic.BLE_MIN_GAP_MS,
        clockMs = SystemClock::elapsedRealtime,
    )

    @Volatile
    private var transport: PadTransport? = null
    private var transportIsUdp = false
    private var bleFastDispatch = false
    private var udpFastKeepAlive = false
    private var latestTouchEventUptimeMs = 0L
    private var lastMeasuredTouchEventUptimeMs = 0L

    @Volatile
    private var running = false
    private var worker: Thread? = null
    private var radioSignaled = false

    fun start() {
        lock.lock()
        try {
            if (running) return
            running = true
            val thread = Thread(::runLoop, "PadLink-ReportPump")
            worker = thread
            thread.start()
        } finally {
            lock.unlock()
        }
    }

    fun stop() {
        lock.lock()
        val thread: Thread?
        try {
            running = false
            thread = worker
            worker = null
            wakeCondition.signalAll()
        } finally {
            lock.unlock()
        }
        try {
            thread?.join(250L)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    fun setTransport(next: PadTransport?, isUdp: Boolean) {
        lock.lock()
        try {
            transport = next
            transportIsUdp = isUdp
            if (isUdp) logic.configureForUdp(fastKeepAlive = udpFastKeepAlive)
            else logic.configureForBle(fastDispatch = bleFastDispatch)
            logic.reset()
            latestTouchEventUptimeMs = 0L
            lastMeasuredTouchEventUptimeMs = 0L
            if (next != null) {
                logic.submit(neutral)
            }
            wakeCondition.signal()
        } finally {
            lock.unlock()
        }
    }

    fun applyTuning(bleFastDispatch: Boolean, udpFastKeepAlive: Boolean) {
        lock.lock()
        try {
            this.bleFastDispatch = bleFastDispatch
            this.udpFastKeepAlive = udpFastKeepAlive
            if (transport != null) {
                if (transportIsUdp) logic.configureForUdp(fastKeepAlive = udpFastKeepAlive)
                else logic.configureForBle(fastDispatch = bleFastDispatch)
                wakeCondition.signal()
            }
        } finally {
            lock.unlock()
        }
    }

    fun packetsPerSec(): Int {
        lock.lock()
        return try {
            logic.packetsPerSec(SystemClock.elapsedRealtime())
        } finally {
            lock.unlock()
        }
    }

    fun setPlayScreen(active: Boolean) {
        lock.lock()
        try {
            if (logic.isPlayScreen != active) {
                logic.isPlayScreen = active
                wakeCondition.signal()
            }
        } finally {
            lock.unlock()
        }
    }

    override fun submit(state: PadState, fingerDown: Boolean, touchEventUptimeMs: Long) {
        lock.lock()
        try {
            logic.submit(state)
            if (touchEventUptimeMs > 0L) {
                logic.onTouchActivity(fingerDown, SystemClock.elapsedRealtime())
                latestTouchEventUptimeMs = touchEventUptimeMs
            } else if (fingerDown) {
                logic.onTouchActivity(true, SystemClock.elapsedRealtime())
            }
            wakeCondition.signal()
        } finally {
            lock.unlock()
        }
    }

    override fun submitNeutral() {
        lock.lock()
        try {
            neutral.reset()
            logic.submit(neutral)
            logic.onTouchActivity(false, SystemClock.elapsedRealtime())
            wakeCondition.signal()
        } finally {
            lock.unlock()
        }
    }

    fun notifyRadioReady() {
        lock.lock()
        try {
            radioSignaled = true
            wakeCondition.signal()
        } finally {
            lock.unlock()
        }
    }

    private fun runLoop() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
        } catch (_: Throwable) {
        }
        while (running) {
            var active: PadTransport? = null
            var sendNowMs = 0L
            var readyToSend = false
            var touchUptimeForSend = 0L
            lock.lock()
            try {
                if (!running) break
                active = transport
                if (active == null) {
                    wakeCondition.await()
                    continue
                }
                val now = SystemClock.elapsedRealtime()
                val wait = logic.nextWaitMs(now)
                if (wait == Long.MAX_VALUE) {
                    wakeCondition.await()
                    continue
                }
                if (wait > 0L) {
                    wakeCondition.await(wait, TimeUnit.MILLISECONDS)
                    continue
                }
                readyToSend = logic.prepareSend(now, workerSendBuf)
                if (readyToSend) {
                    sendNowMs = now
                    radioSignaled = false
                    val evTime = latestTouchEventUptimeMs
                    if (evTime > 0L && evTime != lastMeasuredTouchEventUptimeMs) {
                        touchUptimeForSend = evTime
                    }
                }
            } catch (_: InterruptedException) {
                if (!running) break
            } finally {
                lock.unlock()
            }

            if (!readyToSend || active == null) continue

            // Perform transport I/O outside lock so PadView.onTouchEvent never blocks and BLE callbacks cannot deadlock.
            val accepted = active.send(workerSendBuf)
            if (accepted && touchUptimeForSend > 0L) {
                val ageMs = (SystemClock.uptimeMillis() - touchUptimeForSend).coerceAtLeast(0L)
                LatencyTestRecorder.recordTouchAge(ageMs)
            }

            lock.lock()
            try {
                if (accepted) {
                    if (touchUptimeForSend > 0L) {
                        lastMeasuredTouchEventUptimeMs = touchUptimeForSend
                    }
                    if (transport === active) {
                        logic.commitSend(sendNowMs, workerSendBuf)
                    }
                } else if (running && !radioSignaled) {
                    wakeCondition.await(BUSY_RETRY_MS, TimeUnit.MILLISECONDS)
                }
            } catch (_: InterruptedException) {
                if (!running) break
            } finally {
                lock.unlock()
            }
        }
    }

    private companion object {
        const val BUSY_RETRY_MS = 3L
    }
}
