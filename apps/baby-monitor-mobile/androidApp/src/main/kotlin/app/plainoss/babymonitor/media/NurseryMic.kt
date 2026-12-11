package app.plainoss.babymonitor.media

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * The nursery microphone for cry detection and the level meter: 16 kHz mono PCM, continuously.
 *
 * Without a call it runs its own [AudioRecord]. While WebRTC captures the microphone for a call, two recorders on
 * one microphone would fight (on many phones the second one only gets silence), so it stops its own and takes
 * WebRTC's raw capture instead (before any processing), downmixed and resampled to 16 kHz. When WebRTC stops
 * recording, its own recorder takes over again. The detector sees one uninterrupted stream from the same source.
 */
class NurseryMic(private val context: Context) {
    private val lock = Any()
    private val scheduler = Executors.newSingleThreadScheduledExecutor { Thread(it, "bm-mic-ctl") }

    @Volatile private var listener: ((ShortArray, Int) -> Unit)? = null
    private var own: OwnRecorder? = null
    private var webRtcRecording = false
    private var handingOver = false
    private var fallback: ScheduledFuture<*>? = null
    private var restart: ScheduledFuture<*>? = null

    // WebRTC capture conversion; touched only from WebRTC's record thread.
    private var resampler: Resampler? = null
    private var mono = ShortArray(0)

    /** The audio source both paths use, so levels stay comparable when switching. */
    val audioSource: Int = run {
        val am = context.getSystemService(AudioManager::class.java)
        if (am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true") MediaRecorder.AudioSource.UNPROCESSED
        else MediaRecorder.AudioSource.VOICE_RECOGNITION
    }

    /** Starts delivering PCM to [onPcm]; false when the microphone can't be used (no permission, busy). */
    fun start(onPcm: (ShortArray, Int) -> Unit): Boolean = synchronized(lock) {
        if (!hasPermission()) return false
        listener = onPcm
        if (webRtcRecording || handingOver) return true
        reconcile()
        own != null
    }

    fun stop() = synchronized(lock) {
        listener = null
        reconcile()
    }

    /** A call is about to capture the microphone: release it now so WebRTC gets a clean start. */
    fun handOverToCall(): Unit = synchronized(lock) {
        if (webRtcRecording) return
        handingOver = true
        reconcile()
        fallback?.cancel(false)
        // If the call never starts capturing (it failed to connect), don't stay deaf.
        fallback = scheduler.schedule({
            synchronized(lock) {
                if (handingOver && !webRtcRecording) {
                    handingOver = false
                    reconcile()
                }
            }
        }, HANDOVER_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    }

    /** All calls ended; take the microphone back unless WebRTC still records. */
    fun callsEnded() = synchronized(lock) {
        handingOver = false
        reconcile()
    }

    fun onWebRtcRecordingStarted() = synchronized(lock) {
        webRtcRecording = true
        handingOver = false
        reconcile()
    }

    fun onWebRtcRecordingStopped() = synchronized(lock) {
        webRtcRecording = false
        reconcile()
    }

    /** WebRTC's raw capture (any rate, 16-bit, 1–2 channels), called on its record thread every 10 ms. */
    fun onWebRtcSamples(format: Int, channels: Int, sampleRate: Int, data: ByteArray) {
        if (!webRtcRecording) onWebRtcRecordingStarted()
        val sink = listener ?: return
        if (format != AudioFormat.ENCODING_PCM_16BIT || channels < 1) return
        val frames = data.size / 2 / channels
        if (mono.size < frames) mono = ShortArray(frames)
        downmixPcm16(data, data.size, channels, mono)
        val r = resampler?.takeIf { it.inRate == sampleRate } ?: Resampler(sampleRate, SAMPLE_RATE).also { resampler = it }
        r.process(mono, frames, sink)
    }

    private fun reconcile() {
        val shouldRun = listener != null && !webRtcRecording && !handingOver
        if (shouldRun && own == null) {
            restart?.cancel(false)
            own = OwnRecorder.open(audioSource, ::deliver, ::onOwnFailed)
        } else if (!shouldRun && own != null) {
            own?.close()
            own = null
        }
    }

    private fun deliver(pcm: ShortArray, count: Int) {
        listener?.invoke(pcm, count)
    }

    private fun onOwnFailed(recorder: OwnRecorder) {
        // The recorder died (audio server restart, another app took the mic): retry shortly.
        restart = scheduler.schedule({
            synchronized(lock) {
                if (own === recorder) {
                    own = null
                    recorder.close()
                    reconcile()
                }
            }
        }, RESTART_DELAY_MS, TimeUnit.MILLISECONDS)
    }

    private fun hasPermission() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private class OwnRecorder(private val record: AudioRecord, sink: (ShortArray, Int) -> Unit, onFailed: (OwnRecorder) -> Unit) {
        @Volatile private var running = true
        private val thread = Thread({
            val buf = ShortArray(CHUNK)
            while (running) {
                val n = record.read(buf, 0, buf.size)
                if (n > 0) sink(buf, n)
                else if (n < 0) {
                    if (running) {
                        Log.w(TAG, "AudioRecord read failed: $n")
                        onFailed(this)
                    }
                    break
                }
            }
        }, "bm-mic")

        fun close() {
            running = false
            runCatching { record.stop() }
            if (Thread.currentThread() !== thread) thread.join(500)
            record.release()
        }

        companion object {
            const val CHUNK = SAMPLE_RATE / 50 // 20 ms

            @SuppressLint("MissingPermission") // Checked by the caller.
            fun open(source: Int, sink: (ShortArray, Int) -> Unit, onFailed: (OwnRecorder) -> Unit): OwnRecorder? {
                val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val size = maxOf(min, SAMPLE_RATE / 2 * 2) // ≥ 500 ms, so a busy phone doesn't drop audio
                val record = try {
                    AudioRecord(source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
                } catch (e: Exception) {
                    Log.w(TAG, "can't create AudioRecord", e)
                    return null
                }
                if (record.state != AudioRecord.STATE_INITIALIZED) {
                    record.release()
                    return null
                }
                try {
                    record.startRecording()
                } catch (e: IllegalStateException) {
                    Log.w(TAG, "can't start AudioRecord", e)
                    record.release()
                    return null
                }
                return OwnRecorder(record, sink, onFailed).also { it.thread.start() }
            }
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        private const val TAG = "NurseryMic"
        private const val HANDOVER_TIMEOUT_MS = 4_000L
        private const val RESTART_DELAY_MS = 1_000L
    }
}
