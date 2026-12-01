package app.plainoss.speedometer.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Speed-alert side effects; the session fires them when the engine's alert counters grow. */
interface AlertSink {
    /** Two short pulses, once per crossing. */
    fun vibrate()

    /** A soft tone that ducks music, at most every 30 s (the engine enforces the interval). */
    fun chime()
}

/**
 * Vibration and a ToneGenerator chime. The chime asks for transient, ducking audio focus as
 * navigation guidance, so music dips like it does for turn-by-turn prompts.
 */
class AlertPlayer(context: Context) : AlertSink {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())

    override fun vibrate() {
        val vibrator = vibrator() ?: return
        if (!vibrator.hasVibrator()) return
        val effect = VibrationEffect.createWaveform(PATTERN, -1)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
    }

    override fun chime() {
        val audio = app.getSystemService(AudioManager::class.java) ?: return
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .build()
        audio.requestAudioFocus(focus)
        // Navigation guidance plays on the music stream; ToneGenerator takes the legacy stream.
        val tone = try {
            ToneGenerator(AudioManager.STREAM_MUSIC, VOLUME)
        } catch (_: RuntimeException) {
            audio.abandonAudioFocusRequest(focus)
            return
        }
        tone.startTone(ToneGenerator.TONE_PROP_BEEP2, CHIME_MS)
        handler.postDelayed({
            tone.release()
            audio.abandonAudioFocusRequest(focus)
        }, CHIME_MS + RELEASE_SLACK_MS)
    }

    private fun vibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            app.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            app.getSystemService(Vibrator::class.java)
        }

    private companion object {
        val PATTERN = longArrayOf(0, 140, 110, 140)
        const val VOLUME = 80
        const val CHIME_MS = 400
        const val RELEASE_SLACK_MS = 200L
    }
}
