package app.padlink.haptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import app.padlink.data.TouchHaptics
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Handles zero-allocation touch feedback and game rumble via Android Vibrator.
 */
class PadHaptics(context: Context) {
    private val vibrator: Vibrator? = resolveVibrator(context)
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

    private val rumbleLock = Any()
    @Volatile
    private var rumbleActive = false

    fun onControlPress() {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        val effect = when (touchStrength) {
            TouchHaptics.OFF -> return
            TouchHaptics.LIGHT -> lightEffect
            TouchHaptics.STRONG -> strongEffect
        }
        try {
            vib.vibrate(effect)
        } catch (_: Throwable) {
        }
    }

    fun setRumble(strong: Float, weak: Float, durationMs: Int = DEFAULT_RUMBLE_MS) {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        val intensity = max(strong.coerceIn(0f, 1f), weak.coerceIn(0f, 1f) * 0.72f)
        synchronized(rumbleLock) {
            if (!rumbleEnabled || intensity <= 0.01f) {
                if (rumbleActive) {
                    rumbleActive = false
                    try {
                        vib.cancel()
                    } catch (_: Throwable) {
                    }
                }
                return
            }
            val amp = if (hasAmplitude) {
                (intensity * 255f).roundToInt().coerceIn(1, 255)
            } else {
                VibrationEffect.DEFAULT_AMPLITUDE
            }
            val dur = if (durationMs > 0) durationMs.toLong().coerceIn(20L, MAX_RUMBLE_MS) else DEFAULT_RUMBLE_MS.toLong()
            rumbleActive = true
            try {
                vib.vibrate(VibrationEffect.createOneShot(dur, amp))
            } catch (_: Throwable) {
            }
        }
    }

    fun shutdown() = cancelRumble()

    fun cancelRumble() {
        synchronized(rumbleLock) {
            if (!rumbleActive) return
            rumbleActive = false
            try {
                vibrator?.cancel()
            } catch (_: Throwable) {
            }
        }
    }

    private companion object {
        const val DEFAULT_RUMBLE_MS = 2550
        const val MAX_RUMBLE_MS = 2550L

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
