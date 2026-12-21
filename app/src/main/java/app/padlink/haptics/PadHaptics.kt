package app.padlink.haptics

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Message
import android.os.Process
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import app.padlink.data.TouchHaptics
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Handles zero-allocation touch feedback and game rumble on one dedicated HandlerThread.
 * Never invokes Vibrator IPC on the UI or touch thread; drops queued tap pulses older than 30 ms.
 */
class PadHaptics(context: Context) {
    private val vibrator: Vibrator? = resolveVibrator(context)
    private val hasVibrator: Boolean = vibrator?.hasVibrator() == true
    private val hasAmplitude: Boolean = vibrator?.hasAmplitudeControl() == true

    private val lightEffect: VibrationEffect = if (hasAmplitude) {
        VibrationEffect.createOneShot(10L, 64)
    } else {
        VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
    }

    private val strongEffect: VibrationEffect = if (hasAmplitude) {
        VibrationEffect.createOneShot(18L, 165)
    } else {
        VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
    }

    @Volatile
    var touchStrength: TouchHaptics = TouchHaptics.LIGHT

    @Volatile
    var rumbleEnabled: Boolean = true

    private val tapQueuedAtMs = AtomicLong(0L)
    private val rumbleAmp = AtomicInteger(0)
    private val rumbleDurMs = AtomicInteger(DEFAULT_RUMBLE_MS)
    private val rumbleRequested = AtomicBoolean(false)
    private var rumbleActive = false

    private val thread = HandlerThread("PadLink-Haptics", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    private val handler = Handler(thread.looper, Handler.Callback(::handleMessage))

    /** Zero-allocation tap feedback queued onto the haptics HandlerThread. */
    fun onControlPress() {
        if (!hasVibrator || touchStrength == TouchHaptics.OFF) return
        tapQueuedAtMs.set(SystemClock.uptimeMillis())
        handler.removeMessages(MSG_TAP)
        handler.sendEmptyMessage(MSG_TAP)
    }

    fun setRumble(strong: Float, weak: Float, durationMs: Int = DEFAULT_RUMBLE_MS) {
        if (!hasVibrator) return
        val intensity = max(strong.coerceIn(0f, 1f), weak.coerceIn(0f, 1f) * 0.72f)
        if (!rumbleEnabled || intensity <= 0.01f) {
            rumbleRequested.set(false)
            handler.removeMessages(MSG_RUMBLE)
            handler.sendEmptyMessage(MSG_CANCEL_RUMBLE)
            return
        }
        val amp = if (hasAmplitude) {
            (intensity * 255f).roundToInt().coerceIn(1, 255)
        } else {
            VibrationEffect.DEFAULT_AMPLITUDE
        }
        val dur = if (durationMs > 0) durationMs.coerceIn(20, MAX_RUMBLE_MS) else DEFAULT_RUMBLE_MS
        rumbleAmp.set(amp)
        rumbleDurMs.set(dur)
        rumbleRequested.set(true)
        handler.removeMessages(MSG_CANCEL_RUMBLE)
        handler.removeMessages(MSG_RUMBLE)
        handler.sendEmptyMessage(MSG_RUMBLE)
    }

    fun cancelRumble() {
        if (!hasVibrator) return
        rumbleRequested.set(false)
        handler.removeMessages(MSG_RUMBLE)
        handler.sendEmptyMessage(MSG_CANCEL_RUMBLE)
    }

    fun shutdown() {
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
    }

    private fun handleMessage(msg: Message): Boolean {
        val vib = vibrator ?: return true
        when (msg.what) {
            MSG_TAP -> {
                val ageMs = SystemClock.uptimeMillis() - tapQueuedAtMs.get()
                if (ageMs > MAX_TAP_WAIT_MS) return true
                val effect = when (touchStrength) {
                    TouchHaptics.OFF -> return true
                    TouchHaptics.LIGHT -> lightEffect
                    TouchHaptics.STRONG -> strongEffect
                }
                try {
                    vib.vibrate(effect)
                } catch (_: Throwable) {
                }
            }
            MSG_RUMBLE -> {
                if (!rumbleEnabled || !rumbleRequested.get()) {
                    cancelRumbleOnThread(vib)
                    return true
                }
                val amp = rumbleAmp.get()
                val dur = rumbleDurMs.get().toLong().coerceIn(20L, MAX_RUMBLE_MS.toLong())
                rumbleActive = true
                try {
                    vib.vibrate(VibrationEffect.createOneShot(dur, amp))
                } catch (_: Throwable) {
                }
            }
            MSG_CANCEL_RUMBLE -> cancelRumbleOnThread(vib)
        }
        return true
    }

    private fun cancelRumbleOnThread(vib: Vibrator) {
        if (!rumbleActive) return
        rumbleActive = false
        try {
            vib.cancel()
        } catch (_: Throwable) {
        }
    }

    private companion object {
        const val MSG_TAP = 1
        const val MSG_RUMBLE = 2
        const val MSG_CANCEL_RUMBLE = 3
        const val MAX_TAP_WAIT_MS = 30L
        const val DEFAULT_RUMBLE_MS = 2550
        const val MAX_RUMBLE_MS = 2550

        @Suppress("DEPRECATION")
        fun resolveVibrator(context: Context): Vibrator? {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }
    }
}
