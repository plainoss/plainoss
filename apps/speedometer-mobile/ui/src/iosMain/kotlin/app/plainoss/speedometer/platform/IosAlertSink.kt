package app.plainoss.speedometer.platform

import app.plainoss.speedometer.service.AlertSink
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.AVFAudio.AVAudioPlayer
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionDuckOthers
import platform.AVFAudio.AVAudioSessionCategoryOptionMixWithOthers
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.setActive
import platform.Foundation.NSData
import platform.Foundation.create
import platform.UIKit.UINotificationFeedbackGenerator
import platform.UIKit.UINotificationFeedbackType
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time

/**
 * Speed-alert feedback on iOS: a warning haptic (two short taps) and a soft generated tone
 * that briefly ducks other audio, like navigation prompts. Main thread only.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class IosAlertSink : AlertSink {
    private val haptics = UINotificationFeedbackGenerator()
    private var player: AVAudioPlayer? = null

    override fun vibrate() {
        haptics.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeWarning)
    }

    override fun chime() {
        val session = AVAudioSession.sharedInstance()
        session.setCategory(
            AVAudioSessionCategoryPlayback,
            AVAudioSessionCategoryOptionDuckOthers or AVAudioSessionCategoryOptionMixWithOthers,
            null,
        )
        session.setActive(true, null)
        val tone = AVAudioPlayer(data = toneData, error = null)
        tone.volume = VOLUME
        tone.play()
        player = tone
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (CHIME_MS + RELEASE_SLACK_MS) * 1_000_000L), dispatch_get_main_queue()) {
            if (player === tone) {
                player = null
                session.setActive(false, AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, null)
            }
        }
    }

    private companion object {
        const val CHIME_MS = 400L
        const val RELEASE_SLACK_MS = 200L
        const val VOLUME = 0.8f
        const val RATE = 44_100

        /** Two short sine beeps (880 Hz) with soft edges, as a 16-bit mono WAV. */
        val toneData: NSData by lazy {
            val samples = (RATE * CHIME_MS / 1000).toInt()
            val pcm = ShortArray(samples) { i ->
                val t = i.toDouble() / RATE
                val beep = if (t < 0.17 || t > 0.23) 1.0 else 0.0
                val edge = min(1.0, min(i, samples - i) / (RATE * 0.01))
                (sin(2 * PI * 880 * t) * beep * edge * 0.6 * Short.MAX_VALUE).toInt().toShort()
            }
            val bytes = wav(pcm)
            bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
        }

        fun wav(pcm: ShortArray): ByteArray {
            val dataSize = pcm.size * 2
            val out = ByteArray(44 + dataSize)
            fun text(at: Int, s: String) = s.forEachIndexed { k, c -> out[at + k] = c.code.toByte() }
            fun int32(at: Int, v: Int) = repeat(4) { k -> out[at + k] = (v shr (8 * k)).toByte() }
            fun int16(at: Int, v: Int) = repeat(2) { k -> out[at + k] = (v shr (8 * k)).toByte() }
            text(0, "RIFF"); int32(4, 36 + dataSize); text(8, "WAVE")
            text(12, "fmt "); int32(16, 16); int16(20, 1); int16(22, 1)
            int32(24, RATE); int32(28, RATE * 2); int16(32, 2); int16(34, 16)
            text(36, "data"); int32(40, dataSize)
            pcm.forEachIndexed { i, v -> int16(44 + 2 * i, v.toInt()) }
            return out
        }
    }
}
