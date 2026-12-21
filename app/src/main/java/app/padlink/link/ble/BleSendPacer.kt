package app.padlink.link.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothStatusCodes
import android.os.Build
import android.os.SystemClock
import app.padlink.core.HidReportEncoder
import app.padlink.core.PadState

/**
 * Zero-allocation BLE send pacer and coexistence stall detector.
 * Holds the preallocated 16-byte HID input report buffer, lesson 1 watchdog,
 * and lesson 7 Wi-Fi/BT coexistence stall window.
 */
internal class BleSendPacer(
    private val onCoexWarning: () -> Unit,
) {
    private val lock = Any()
    private val reportBuf = ByteArray(HidReportEncoder.INPUT_REPORT_SIZE)
    private var inFlight = false
    private var inFlightSinceMs = 0L
    private var missedConfirmations = 0
    private var paceByTimeMode = false
    private var lastTimePacedSendMs = 0L

    private val stallTimesMs = LongArray(STALL_THRESHOLD_COUNT)
    private var stallWriteIdx = 0
    private var stallCount = 0
    private var coexWarningShown = false

    init {
        HidReportEncoder.encode(PadState(), reportBuf, 0)
    }

    fun copyLatestReport(): ByteArray = synchronized(lock) { reportBuf.copyOf() }

    fun isInFlight(): Boolean = synchronized(lock) { inFlight }

    fun resetFlight() {
        synchronized(lock) {
            inFlight = false
            missedConfirmations = 0
            paceByTimeMode = false
        }
    }

    fun trySend(
        state: PadState,
        server: BluetoothGattServer,
        device: BluetoothDevice,
        inputChar: BluetoothGattCharacteristic,
    ): Boolean {
        val now = SystemClock.elapsedRealtime()
        var triggerCoex = false
        val ok = synchronized(lock) {
            // lesson 1: one notification in flight; after 3 missed 100 ms confirmations, pace by time until one arrives.
            if (!paceByTimeMode) {
                if (inFlight) {
                    if (now - inFlightSinceMs < WATCHDOG_MS) return false
                    missedConfirmations++
                    if (recordStallLocked(now)) triggerCoex = true
                    inFlight = false
                    if (missedConfirmations >= WATCHDOG_MISS_LIMIT) paceByTimeMode = true
                }
            } else if (now - lastTimePacedSendMs < TIME_PACE_GAP_MS) {
                return false
            }

            HidReportEncoder.encode(state, reportBuf, 0)
            val sent = notifyChar(server, device, inputChar, reportBuf)
            if (sent) {
                inFlight = true
                inFlightSinceMs = now
                lastTimePacedSendMs = now
            }
            sent
        }
        if (triggerCoex) onCoexWarning()
        return ok
    }

    fun onNotificationSent() {
        val now = SystemClock.elapsedRealtime()
        var triggerCoex = false
        synchronized(lock) {
            val durMs = if (inFlight) (now - inFlightSinceMs).coerceAtLeast(0L) else 0L
            inFlight = false
            missedConfirmations = 0
            paceByTimeMode = false
            if (durMs > STALL_MS) {
                triggerCoex = recordStallLocked(now)
            }
        }
        if (triggerCoex) onCoexWarning()
    }

    private fun recordStallLocked(nowMs: Long): Boolean {
        // lesson 7: warn once if BLE sends stall > 80 ms several times in 10 s (Wi-Fi/BT radio coexistence).
        if (coexWarningShown) return false
        stallTimesMs[stallWriteIdx] = nowMs
        stallWriteIdx = (stallWriteIdx + 1) % STALL_THRESHOLD_COUNT
        if (stallCount < STALL_THRESHOLD_COUNT) stallCount++
        if (stallCount >= STALL_THRESHOLD_COUNT) {
            var oldest = Long.MAX_VALUE
            for (i in 0 until STALL_THRESHOLD_COUNT) {
                if (stallTimesMs[i] < oldest) oldest = stallTimesMs[i]
            }
            if (nowMs - oldest <= STALL_WINDOW_MS) {
                coexWarningShown = true
                return true
            }
        }
        return false
    }

    companion object {
        private const val WATCHDOG_MS = 100L
        private const val WATCHDOG_MISS_LIMIT = 3
        private const val TIME_PACE_GAP_MS = 8L
        private const val STALL_MS = 80L
        private const val STALL_WINDOW_MS = 10_000L
        private const val STALL_THRESHOLD_COUNT = 4

        @Suppress("DEPRECATION")
        @SuppressLint("MissingPermission")
        fun notifyChar(
            server: BluetoothGattServer,
            device: BluetoothDevice,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ): Boolean = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                server.notifyCharacteristicChanged(device, characteristic, false, value) == BluetoothStatusCodes.SUCCESS
            } else {
                characteristic.value = value
                server.notifyCharacteristicChanged(device, characteristic, false)
            }
        } catch (_: Throwable) {
            false
        }
    }
}
