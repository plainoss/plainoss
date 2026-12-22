package app.plainoss.tuner.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

/** Plays reference tones with a static [AudioTrack] per tone; a new tone stops the previous one. */
class AndroidTonePlayer(override val sampleRate: Int = 48000) : TonePlayer {
    private var track: AudioTrack? = null

    /** Plays [samples]; if audio output is unavailable (busy, no device) the tone is silently skipped. */
    @Synchronized
    override fun play(samples: FloatArray) {
        stop()
        if (samples.isEmpty()) return
        val t = try {
            build(samples.size)
        } catch (_: UnsupportedOperationException) {
            return
        } catch (_: IllegalArgumentException) {
            return
        }
        if (t.state == AudioTrack.STATE_NO_STATIC_DATA && t.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING) > 0) {
            runCatching { t.play() }.onSuccess { track = t }.onFailure { t.release() }
        } else {
            t.release()
        }
    }

    private fun build(size: Int): AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build(),
        )
        .setTransferMode(AudioTrack.MODE_STATIC)
        .setBufferSizeInBytes(size * Float.SIZE_BYTES)
        .build()

    @Synchronized
    override fun stop() {
        track?.let {
            try {
                it.stop()
            } catch (_: IllegalStateException) {
            }
            it.release()
        }
        track = null
    }
}
