package app.plainoss.tuner.audio

import android.Manifest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import androidx.annotation.RequiresPermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive

/**
 * Microphone via [AudioRecord] as mono PCM (float preferred, 16-bit fallback). Prefers
 * [MediaRecorder.AudioSource.VOICE_RECOGNITION] (flat response, AGC and noise suppression disabled
 * by default per Android CDD 5.4.1, nominal room-level sensitivity) and falls back to
 * [MediaRecorder.AudioSource.MIC]. Avoids UNPROCESSED because Android CDD 5.4.2 mandates
 * calibrating it ~18 dB quieter (−36 dBFS at 94 dB SPL, low hardware ADC gain) for 130 dB SPL
 * headroom, which pushes normal instruments near or below the noise gate. Also explicitly disables
 * platform AGC/NS/AEC effects on the recording session when present.
 *
 * Reads block on Dispatchers.IO; cancelling the collector stops and releases the recorder.
 */
class AndroidAudioInput(audioManager: AudioManager) : AudioInput {
    private val nativeRate: Int = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
        ?.toIntOrNull()?.takeIf { it in 22050..96000 } ?: 48000

    /** The rate of the recorder that actually opened; read by the tracker after capture starts. */
    @Volatile
    override var sampleRate: Int = nativeRate
        private set

    internal val sources: List<Int> = PREFERRED_SOURCES

    @Volatile
    internal var activeSource: Int = PREFERRED_SOURCES.first()
        private set

    @Volatile
    internal var activeEncoding: Int = PREFERRED_ENCODINGS.first()
        private set

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    override fun samples(chunkSize: Int): Flow<FloatArray> = flow {
        require(chunkSize > 0) { "chunkSize must be positive" }
        val (config, session) = openAndStart(chunkSize)
        sampleRate = config.sampleRate
        activeSource = config.source
        activeEncoding = config.encoding
        try {
            val pcm16 = if (config.encoding == AudioFormat.ENCODING_PCM_16BIT) ShortArray(chunkSize) else null
            while (currentCoroutineContext().isActive) {
                if (pcm16 == null) {
                    val buffer = FloatArray(chunkSize)
                    val read = session.record.read(buffer, 0, chunkSize, AudioRecord.READ_BLOCKING)
                    check(read >= 0) { "Microphone read failed: $read" }
                    currentCoroutineContext().ensureActive()
                    if (read > 0) emit(if (read == chunkSize) buffer else buffer.copyOf(read))
                } else {
                    val read = session.record.read(pcm16, 0, chunkSize, AudioRecord.READ_BLOCKING)
                    check(read >= 0) { "Microphone read failed: $read" }
                    currentCoroutineContext().ensureActive()
                    if (read > 0) emit(pcm16ToFloat(pcm16, read))
                }
            }
        } finally {
            session.close()
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Opens, disables platform preprocessors on, and starts the first configuration the device
     * accepts and actually starts recording on: VOICE_RECOGNITION first (float then 16-bit), then
     * MIC; native rate first, then 48 kHz and 44.1 kHz.
     */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun openAndStart(chunkSize: Int): Pair<CaptureConfig, CaptureSession> =
        openFirst(candidateConfigs(nativeRate, sources)) { config ->
            val minBytes = AudioRecord.getMinBufferSize(config.sampleRate, AudioFormat.CHANNEL_IN_MONO, config.encoding)
            if (minBytes <= 0) return@openFirst null
            val bytesPerSample = if (config.encoding == AudioFormat.ENCODING_PCM_FLOAT) Float.SIZE_BYTES else Short.SIZE_BYTES
            val record = try {
                AudioRecord(
                    config.source,
                    config.sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    config.encoding,
                    maxOf(minBytes, chunkSize * 4 * bytesPerSample),
                )
            } catch (_: Exception) {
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
            } catch (_: Exception) {
                false
            }
            if (!started) {
                CaptureSession(record, effects).close()
                return@openFirst null
            }
            CaptureSession(record, effects)
        }

    private class CaptureSession(
        val record: AudioRecord,
        private val effects: List<AudioEffect>,
    ) {
        fun close() {
            if (record.state == AudioRecord.STATE_INITIALIZED) {
                try {
                    record.stop()
                } catch (_: IllegalStateException) {
                }
            }
            effects.forEach {
                try {
                    it.release()
                } catch (_: RuntimeException) {
                }
            }
            record.release()
        }
    }

    internal data class CaptureConfig(val source: Int, val encoding: Int, val sampleRate: Int)

    internal companion object {
        val PREFERRED_SOURCES: List<Int> = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )

        val PREFERRED_ENCODINGS: List<Int> = listOf(
            AudioFormat.ENCODING_PCM_FLOAT,
            AudioFormat.ENCODING_PCM_16BIT,
        )

        fun candidateConfigs(
            nativeRate: Int,
            sources: List<Int> = PREFERRED_SOURCES,
            encodings: List<Int> = PREFERRED_ENCODINGS,
        ): List<CaptureConfig> {
            val rates = listOf(nativeRate, 48000, 44100).distinct()
            return buildList {
                for (source in sources) {
                    for (encoding in encodings) {
                        for (rate in rates) {
                            add(CaptureConfig(source, encoding, rate))
                        }
                    }
                }
            }
        }

        fun <T> openFirst(configs: List<CaptureConfig>, attempt: (CaptureConfig) -> T?): Pair<CaptureConfig, T> {
            for (config in configs) {
                val opened = attempt(config)
                if (opened != null) return config to opened
            }
            error("Microphone unavailable")
        }

        fun pcm16ToFloat(pcm: ShortArray, count: Int): FloatArray =
            FloatArray(count) { pcm[it] / 32768f }

        /**
         * Disables any platform preprocessing effects attached to [sessionId]. Returned handles
         * must stay alive until the [AudioRecord] is released so the framework does not re-enable
         * default preprocessors while recording.
         */
        fun disablePreprocessing(sessionId: Int): List<AudioEffect> = buildList {
            fun disable(available: () -> Boolean, create: () -> AudioEffect?) {
                if (runCatching(available).getOrDefault(false).not()) return
                val effect = runCatching(create).getOrNull() ?: return
                if (runCatching { effect.setEnabled(false) }.getOrNull() == AudioEffect.SUCCESS) add(effect)
                else {
                    try {
                        effect.release()
                    } catch (_: RuntimeException) {
                    }
                }
            }
            disable(AutomaticGainControl::isAvailable) { AutomaticGainControl.create(sessionId) }
            disable(NoiseSuppressor::isAvailable) { NoiseSuppressor.create(sessionId) }
            disable(AcousticEchoCanceler::isAvailable) { AcousticEchoCanceler.create(sessionId) }
        }
    }
}
