package app.plainoss.babymonitor.media

import android.media.MediaRecorder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class NurseryMicTest {
    @Test
    fun usesVoiceRecognitionWithMicFallbackAndAvoidsUnprocessed() {
        assertEquals(MediaRecorder.AudioSource.VOICE_RECOGNITION, NurseryMic.AUDIO_SOURCE)
        assertEquals(
            listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC),
            NurseryMic.candidateSources(),
        )
        assertFalse(MediaRecorder.AudioSource.UNPROCESSED in NurseryMic.candidateSources())
    }

    @Test
    fun deduplicatesFallbackWhenPreferredIsAlreadyMic() {
        assertEquals(
            listOf(MediaRecorder.AudioSource.MIC),
            NurseryMic.candidateSources(MediaRecorder.AudioSource.MIC),
        )
    }

    @Test
    fun candidateConfigsTryRatesOnVoiceRecognitionBeforeMicFallback() {
        assertEquals(
            listOf(
                NurseryMic.CaptureConfig(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16_000),
                NurseryMic.CaptureConfig(MediaRecorder.AudioSource.VOICE_RECOGNITION, 48_000),
                NurseryMic.CaptureConfig(MediaRecorder.AudioSource.VOICE_RECOGNITION, 44_100),
                NurseryMic.CaptureConfig(MediaRecorder.AudioSource.MIC, 16_000),
                NurseryMic.CaptureConfig(MediaRecorder.AudioSource.MIC, 48_000),
                NurseryMic.CaptureConfig(MediaRecorder.AudioSource.MIC, 44_100),
            ),
            NurseryMic.candidateConfigs(),
        )
    }

    @Test
    fun openFirstFallsBackByRateThenSourceAndReturnsNullIfAllFail() {
        val configs = NurseryMic.candidateConfigs()

        val rateFallback = assertNotNull(
            NurseryMic.openFirst(configs) { c -> if (c.sampleRate == 48_000) "ok" else null },
        )
        assertEquals(MediaRecorder.AudioSource.VOICE_RECOGNITION, rateFallback.first.source)
        assertEquals(48_000, rateFallback.first.sampleRate)

        val sourceFallback = assertNotNull(
            NurseryMic.openFirst(configs) { c -> if (c.source == MediaRecorder.AudioSource.MIC) "ok" else null },
        )
        assertEquals(MediaRecorder.AudioSource.MIC, sourceFallback.first.source)
        assertEquals(16_000, sourceFallback.first.sampleRate)

        assertNull(NurseryMic.openFirst(configs) { null })
    }
}
