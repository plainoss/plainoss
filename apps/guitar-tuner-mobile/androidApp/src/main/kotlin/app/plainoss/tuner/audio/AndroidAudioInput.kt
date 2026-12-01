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
    override val sampleRate: Int = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
        ?.toIntOrNull()?.takeIf { it in 22050..96000 } ?: 48000

    private val source: Int =
        if (audioManager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true") {
            MediaRecorder.AudioSource.UNPROCESSED
        } else {
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    override fun samples(chunkSize: Int): Flow<FloatArray> = flow {
        val minBytes = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        check(minBytes > 0) { "Unsupported input format" }
        val record = AudioRecord(
            source, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT,
            maxOf(minBytes, chunkSize * 4 * Float.SIZE_BYTES),
        )
        try {
            check(record.state == AudioRecord.STATE_INITIALIZED) { "Microphone unavailable" }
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
}
