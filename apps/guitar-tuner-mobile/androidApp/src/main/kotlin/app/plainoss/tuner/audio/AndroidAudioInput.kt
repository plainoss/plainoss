package app.plainoss.tuner.audio

import android.Manifest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive

/**
 * Microphone via [AudioRecord] as mono float PCM. Prefers the UNPROCESSED source (no automatic
 * gain or noise suppression, which bend pitch readings) and falls back to VOICE_RECOGNITION.
 * Reads block on Dispatchers.IO; cancelling the collector stops and releases the recorder.
 */
class AndroidAudioInput(audioManager: AudioManager) : AudioInput {
    private val nativeRate: Int = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
        ?.toIntOrNull()?.takeIf { it in 22050..96000 } ?: 48000

    /** The rate of the recorder that actually opened; read by the tracker after capture starts. */
    @Volatile
    override var sampleRate: Int = nativeRate
        private set

    private val sources: List<Int> = buildList {
        if (audioManager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true") {
            add(MediaRecorder.AudioSource.UNPROCESSED)
        }
        add(MediaRecorder.AudioSource.VOICE_RECOGNITION)
        add(MediaRecorder.AudioSource.MIC)
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    override fun samples(chunkSize: Int): Flow<FloatArray> = flow {
        val record = open(chunkSize)
        try {
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Microphone busy" }
            while (currentCoroutineContext().isActive) {
                val buffer = FloatArray(chunkSize)
                val read = record.read(buffer, 0, chunkSize, AudioRecord.READ_BLOCKING)
                check(read >= 0) { "Microphone read failed: $read" }
                currentCoroutineContext().ensureActive()
                if (read > 0) emit(if (read == chunkSize) buffer else buffer.copyOf(read))
            }
        } finally {
            if (record.state == AudioRecord.STATE_INITIALIZED) runCatching { record.stop() }
            record.release()
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Opens the first source and rate the device accepts: UNPROCESSED (no gain control or noise
     * suppression, which bend pitch) where supported, then VOICE_RECOGNITION and MIC; the native
     * rate first, then 48 kHz and the always-supported 44.1 kHz.
     */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun open(chunkSize: Int): AudioRecord {
        for (source in sources) for (rate in listOf(nativeRate, 48000, 44100).distinct()) {
            val minBytes = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            if (minBytes <= 0) continue
            val record = try {
                AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, maxOf(minBytes, chunkSize * 4 * Float.SIZE_BYTES))
            } catch (_: IllegalArgumentException) {
                continue
            }
            if (record.state == AudioRecord.STATE_INITIALIZED) {
                sampleRate = rate
                return record
            }
            record.release()
        }
        error("Microphone unavailable")
    }
}
