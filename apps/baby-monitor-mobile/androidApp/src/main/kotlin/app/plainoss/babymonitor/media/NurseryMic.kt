package app.plainoss.babymonitor.media

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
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

    /**
     * The audio source both paths use, so levels stay comparable when switching.
     *
     * Uses [MediaRecorder.AudioSource.VOICE_RECOGNITION] rather than UNPROCESSED: Android CDD 5.4.2
     * calibrates UNPROCESSED ~18 dB quieter (−36 dBFS at 94 dB SPL, low hardware ADC gain) for 130 dB
     * SPL headroom, which leaves nursery audio near-silent and quantizes quiet rooms to zeros in 16-bit
     * PCM. VOICE_RECOGNITION disables AGC and noise suppression by default per CDD 5.4.1 while keeping
     * nominal room-level sensitivity (−22.4 dBFS at 90 dB SPL). Updated if [OwnRecorder] has to fall
     * back to [MediaRecorder.AudioSource.MIC], so WebRTC uses the same working source.
     */
    @Volatile var audioSource: Int = AUDIO_SOURCE
        private set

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
            own = OwnRecorder.open(AUDIO_SOURCE, ::deliver, ::onOwnFailed)?.also { audioSource = it.source }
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

    private class OwnRecorder(
        val source: Int,
        private val sampleRate: Int,
        private val record: AudioRecord,
        private val effects: List<AudioEffect>,
        sink: (ShortArray, Int) -> Unit,
        onFailed: (OwnRecorder) -> Unit,
    ) {
        @Volatile private var running = true
        private val thread = Thread({
            val buf = ShortArray(sampleRate / 50) // 20 ms
            val ownResampler = if (sampleRate == SAMPLE_RATE) null else Resampler(sampleRate, SAMPLE_RATE)
            while (running) {
                val n = record.read(buf, 0, buf.size)
                if (n > 0) {
                    if (ownResampler == null) sink(buf, n) else ownResampler.process(buf, n, sink)
                } else if (n < 0) {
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
            effects.forEach { runCatching { it.release() } }
            record.release()
        }

        companion object {
            @SuppressLint("MissingPermission") // Checked by the caller.
            fun open(source: Int, sink: (ShortArray, Int) -> Unit, onFailed: (OwnRecorder) -> Unit): OwnRecorder? =
                openFirst(candidateConfigs(source)) { config ->
                    val min = AudioRecord.getMinBufferSize(config.sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                    if (min <= 0) return@openFirst null
                    val size = maxOf(min, config.sampleRate / 2 * 2) // ≥ 500 ms, so a busy phone doesn't drop audio
                    val record = try {
                        AudioRecord(config.source, config.sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
                    } catch (e: Exception) {
                        Log.w(TAG, "can't create AudioRecord for $config", e)
                        return@openFirst null
                    }
                    if (record.state != AudioRecord.STATE_INITIALIZED) {
                        record.release()
                        return@openFirst null
                    }
                    val effects = disablePreprocessing(record.audioSessionId)
                    val started = try {
                        record.startRecording()
                        record.recordingState == AudioRecord.RECORDSTATE_RECORDING
                    } catch (e: Exception) {
                        Log.w(TAG, "can't start AudioRecord for $config", e)
                        false
                    }
                    if (!started) {
                        Log.w(TAG, "AudioRecord not recording for $config")
                        runCatching { record.stop() }
                        effects.forEach { runCatching { it.release() } }
                        record.release()
                        return@openFirst null
                    }
                    OwnRecorder(config.source, config.sampleRate, record, effects, sink, onFailed).also { it.thread.start() }
                }?.second

            /**
             * Disables any platform preprocessing effects attached to [sessionId]. Returned handles
             * stay alive until [OwnRecorder.close] so default preprocessors aren't re-enabled.
             */
            fun disablePreprocessing(sessionId: Int): List<AudioEffect> = buildList {
                fun disable(available: () -> Boolean, create: () -> AudioEffect?) {
                    if (runCatching(available).getOrDefault(false).not()) return
                    val effect = runCatching(create).getOrNull() ?: return
                    if (runCatching { effect.setEnabled(false) }.getOrNull() == AudioEffect.SUCCESS) add(effect)
                    else runCatching { effect.release() }
                }
                disable(AutomaticGainControl::isAvailable) { AutomaticGainControl.create(sessionId) }
                disable(NoiseSuppressor::isAvailable) { NoiseSuppressor.create(sessionId) }
                disable(AcousticEchoCanceler::isAvailable) { AcousticEchoCanceler.create(sessionId) }
            }
        }
    }

    internal data class CaptureConfig(val source: Int, val sampleRate: Int)

    companion object {
        const val SAMPLE_RATE = 16_000
        const val AUDIO_SOURCE = MediaRecorder.AudioSource.VOICE_RECOGNITION
        private const val TAG = "NurseryMic"
        private const val HANDOVER_TIMEOUT_MS = 4_000L
        private const val RESTART_DELAY_MS = 1_000L

        internal val CANDIDATE_RATES: List<Int> = listOf(SAMPLE_RATE, 48_000, 44_100)

        internal fun candidateSources(preferred: Int = AUDIO_SOURCE): List<Int> =
            listOf(preferred, MediaRecorder.AudioSource.MIC).distinct()

        internal fun candidateConfigs(preferred: Int = AUDIO_SOURCE): List<CaptureConfig> = buildList {
            for (source in candidateSources(preferred)) {
                for (rate in CANDIDATE_RATES) {
                    add(CaptureConfig(source, rate))
                }
            }
        }

        internal fun <T> openFirst(configs: List<CaptureConfig>, attempt: (CaptureConfig) -> T?): Pair<CaptureConfig, T>? {
            for (config in configs) {
                val opened = attempt(config)
                if (opened != null) return config to opened
            }
            return null
        }
    }
}
