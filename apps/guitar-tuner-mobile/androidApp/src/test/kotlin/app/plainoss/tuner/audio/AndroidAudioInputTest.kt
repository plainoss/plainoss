package app.plainoss.tuner.audio

import android.media.AudioFormat
import android.media.MediaRecorder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class AndroidAudioInputTest {
    @Test
    fun prefersVoiceRecognitionWithMicFallbackAndAvoidsUnprocessed() {
        assertEquals(
            listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC),
            AndroidAudioInput.PREFERRED_SOURCES,
        )
        assertFalse(MediaRecorder.AudioSource.UNPROCESSED in AndroidAudioInput.PREFERRED_SOURCES)
    }

    @Test
    fun candidateConfigsTryVoiceRecognitionFloatAnd16BitBeforeMicFallback() {
        val configs = AndroidAudioInput.candidateConfigs(nativeRate = 48000)
        assertEquals(
            listOf(
                AndroidAudioInput.CaptureConfig(MediaRecorder.AudioSource.VOICE_RECOGNITION, AudioFormat.ENCODING_PCM_FLOAT, 48000),
                AndroidAudioInput.CaptureConfig(MediaRecorder.AudioSource.VOICE_RECOGNITION, AudioFormat.ENCODING_PCM_FLOAT, 44100),
                AndroidAudioInput.CaptureConfig(MediaRecorder.AudioSource.VOICE_RECOGNITION, AudioFormat.ENCODING_PCM_16BIT, 48000),
                AndroidAudioInput.CaptureConfig(MediaRecorder.AudioSource.VOICE_RECOGNITION, AudioFormat.ENCODING_PCM_16BIT, 44100),
                AndroidAudioInput.CaptureConfig(MediaRecorder.AudioSource.MIC, AudioFormat.ENCODING_PCM_FLOAT, 48000),
                AndroidAudioInput.CaptureConfig(MediaRecorder.AudioSource.MIC, AudioFormat.ENCODING_PCM_FLOAT, 44100),
                AndroidAudioInput.CaptureConfig(MediaRecorder.AudioSource.MIC, AudioFormat.ENCODING_PCM_16BIT, 48000),
                AndroidAudioInput.CaptureConfig(MediaRecorder.AudioSource.MIC, AudioFormat.ENCODING_PCM_16BIT, 44100),
            ),
            configs,
        )
    }

    @Test
    fun openFirstFallsBackTo16BitBeforeMicAndToMicWhenVoiceRecognitionFails() {
        val configs = AndroidAudioInput.candidateConfigs(nativeRate = 48000)

        val (pcm16Config, _) = AndroidAudioInput.openFirst(configs) { c ->
            if (c.encoding == AudioFormat.ENCODING_PCM_16BIT) "ok" else null
        }
        assertEquals(MediaRecorder.AudioSource.VOICE_RECOGNITION, pcm16Config.source)
        assertEquals(AudioFormat.ENCODING_PCM_16BIT, pcm16Config.encoding)

        val (micConfig, _) = AndroidAudioInput.openFirst(configs) { c ->
            if (c.source == MediaRecorder.AudioSource.MIC) "ok" else null
        }
        assertEquals(MediaRecorder.AudioSource.MIC, micConfig.source)
        assertEquals(AudioFormat.ENCODING_PCM_FLOAT, micConfig.encoding)

        assertFailsWith<IllegalStateException> {
            AndroidAudioInput.openFirst(configs) { null }
        }
    }

    @Test
    fun pcm16ToFloatScalesFullRangeAndRespectsCount() {
        val pcm = shortArrayOf(Short.MIN_VALUE, 0, Short.MAX_VALUE, 12345)
        val floats = AndroidAudioInput.pcm16ToFloat(pcm, count = 3)
        assertEquals(3, floats.size)
        assertEquals(-1.0f, floats[0], 1e-6f)
        assertEquals(0.0f, floats[1], 1e-6f)
        assertEquals(32767f / 32768f, floats[2], 1e-6f)
    }
}
