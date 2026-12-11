package app.plainoss.tuner.audio

import android.Manifest
import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaRecorder
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

@RunWith(AndroidJUnit4::class)
class AndroidAudioInputDeviceTest {
    @get:Rule
    val mic: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @SuppressLint("MissingPermission")
    @Test
    fun capturesWithVoiceRecognitionAndRestartsCleanly() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val am = context.getSystemService(AudioManager::class.java)
        val input = AndroidAudioInput(am)
        assertEquals(
            listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC),
            input.sources,
        )

        val chunks = withTimeout(10_000) { input.samples(1024).take(10).toList() }
        assertEquals(10, chunks.size)
        assertEquals(MediaRecorder.AudioSource.VOICE_RECOGNITION, input.activeSource)
        assertTrue(
            "encoding=${input.activeEncoding}",
            input.activeEncoding == AudioFormat.ENCODING_PCM_FLOAT || input.activeEncoding == AudioFormat.ENCODING_PCM_16BIT,
        )
        assertTrue("sampleRate=${input.sampleRate}", input.sampleRate in 22050..96000)
        assertTrue(chunks.all { it.size == 1024 && it.all(Float::isFinite) })

        var sumSq = 0.0
        var count = 0
        for (c in chunks) for (s in c) { sumSq += s.toDouble() * s; count++ }
        val rms = sqrt(sumSq / count)
        val db = 20.0 * log10(max(rms, 1e-6))
        Log.i(
            "TunerAudioTest",
            "unprocessedProp=${am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)} rate=${input.sampleRate} enc=${input.activeEncoding} rms=$rms db=$db",
        )

        // Closing the first collector must release the AudioRecord and effects cleanly for immediate reuse.
        val again = withTimeout(10_000) { input.samples(1024).take(3).toList() }
        assertEquals(3, again.size)
    }
}
