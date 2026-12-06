package app.plainoss.babymonitor.platform

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * The phone's vibrator. An alarm's vibration is an alarm (it buzzes in silent mode too) and repeats until
 * [stopAlarm]; a chime's short tap is a notification's, so it follows the ringer mode. While the alarm buzzes, other
 * vibrations wait: one would replace it.
 */
class AndroidVibration(context: Context) {
    private val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
        context.getSystemService(VibratorManager::class.java).defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }
    @Volatile private var alarming = false

    /** [cycle] ([off, on, off, …] ms) over and over, as an alarm, until [stopAlarm]. */
    fun startAlarm(cycle: LongArray) {
        alarming = true
        play(cycle, alarm = true, repeat = true)
    }

    fun stopAlarm() {
        if (!alarming) return
        alarming = false
        vibrator.cancel()
    }

    /** Once: as an alarm (an alert in silent mode too) or as a notification (a chime's tap). */
    fun vibrate(pattern: LongArray, alarm: Boolean) {
        if (alarming) return
        play(pattern, alarm, repeat = false)
    }

    private fun play(pattern: LongArray, alarm: Boolean, repeat: Boolean) {
        if (pattern.isEmpty() || !vibrator.hasVibrator()) return
        // A waveform repeats from the index given (the whole cycle), or plays once with -1.
        val effect = VibrationEffect.createWaveform(pattern, if (repeat) 0 else -1)
        if (Build.VERSION.SDK_INT >= 33) {
            val usage = if (alarm) VibrationAttributes.USAGE_ALARM else VibrationAttributes.USAGE_NOTIFICATION
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(usage))
        } else {
            val usage = if (alarm) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION_EVENT
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(usage).build())
        }
    }
}
