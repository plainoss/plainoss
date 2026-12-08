package app.plainoss.babymonitor.platform

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import kotlin.math.min

/**
 * The parent's alarm (alarm stream, so it sounds in silent mode and through most Do Not Disturb setups, and a
 * vibration that repeats as long as it sounds) and short chimes (notification sound and tap, following the ringer).
 */
class AndroidSound(private val context: Context, private val vibration: AndroidVibration) : SoundPlatform {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var alarm: StreamPlayer? = null
    private var focus: AudioFocusRequest? = null

    @Synchronized
    override fun startAlarm(kind: AlarmKind) {
        alarm?.stop()
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        requestFocus(attrs)
        val cycle = ToneSynth.alarmCycle(kind)
        val startedAt = SystemClock.elapsedRealtime()
        // The alarm starts gentle and grows to full volume over 20 s.
        alarm = try {
            StreamPlayer("alarm", attrs, ToneSynth.SAMPLE_RATE) { _ ->
                val gain = ToneSynth.rampGain(SystemClock.elapsedRealtime() - startedAt)
                ShortArray(cycle.size) { (cycle[it] * gain).toInt().toShort() }
            }.also { it.start() }
        } catch (e: Exception) {
            Log.e(TAG, "alarm failed", e)
            null
        }
        vibration.startAlarm(ALARM_VIBRATION)
    }

    @Synchronized
    override fun stopAlarm() {
        alarm?.stop()
        alarm = null
        vibration.stopAlarm()
        abandonFocus()
    }

    override fun chime(kind: AlarmKind) {
        vibration.vibrate(longArrayOf(0, 60), alarm = false)
        val pcm = ToneSynth.chime(kind)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        try {
            val track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(monoFormat(ToneSynth.SAMPLE_RATE))
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
            track.write(pcm, 0, pcm.size)
            track.play()
            val ms = pcm.size * 1000L / ToneSynth.SAMPLE_RATE + 200
            main.postDelayed({ runCatching { track.stop() }; track.release() }, ms)
        } catch (e: Exception) {
            Log.w(TAG, "chime failed", e)
        }
    }

    private fun requestFocus(attrs: AudioAttributes) {
        abandonFocus()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { }
            .build()
        audioManager.requestAudioFocus(request)
        focus = request
    }

    private fun abandonFocus() {
        focus?.let { audioManager.abandonAudioFocusRequest(it) }
        focus = null
    }

    /** Writes [nextChunk] over and over to a streaming AudioTrack on its own thread until stopped. */
    private class StreamPlayer(
        name: String,
        attrs: AudioAttributes,
        private val sampleRate: Int,
        private val nextChunk: (Int) -> ShortArray,
    ) {
        @Volatile private var running = true
        private val track: AudioTrack = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(monoFormat(sampleRate))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(
                maxOf(
                    AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT),
                    sampleRate / 5 * 2, // 200 ms
                ),
            )
            .build()
        private val thread = Thread({ run() }, "bm-$name")

        fun start() = thread.start()

        fun stop() {
            running = false
            thread.interrupt()
        }

        private fun run() {
            try {
                track.play()
                var n = 0
                while (running) {
                    val chunk = nextChunk(n++)
                    var off = 0
                    while (running && off < chunk.size) {
                        val len = min(chunk.size - off, sampleRate / 10)
                        val written = track.write(chunk, off, len)
                        if (written < 0) {
                            Log.w(TAG, "AudioTrack write failed: $written")
                            running = false
                            break
                        }
                        off += written
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "player stopped", e)
            } finally {
                runCatching { track.pause(); track.flush(); track.stop() }
                track.release()
            }
        }
    }

    private companion object {
        const val TAG = "AndroidSound"

        fun monoFormat(rate: Int): AudioFormat = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(rate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
    }
}
