package app.plainoss.babymonitor.media

import android.Manifest
import android.media.AudioManager
import android.media.MediaRecorder
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class NurseryMicDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var mic: NurseryMic

    @Before
    fun setUp() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        mic = NurseryMic(context)
    }

    @After
    fun tearDown() {
        mic.stop()
    }

    @Test
    fun capturesWithVoiceRecognitionAndRestartsCleanly() {
        assertEquals(MediaRecorder.AudioSource.VOICE_RECOGNITION, mic.audioSource)

        val warmupChunks = 10 // ~200 ms codec startup transient
        val measureChunks = 20 // ~400 ms steady-state capture
        val enough = CountDownLatch(warmupChunks + measureChunks)
        val seenChunks = AtomicInteger()
        val totalSamples = AtomicLong()
        val zeroSamples = AtomicLong()
        val sumSqLock = Any()
        var sumSq = 0.0

        assertTrue(
            mic.start { pcm, count ->
                val chunkIndex = seenChunks.incrementAndGet()
                if (chunkIndex > warmupChunks) {
                    var localSq = 0.0
                    var localZeros = 0L
                    for (i in 0 until count) {
                        val v = pcm[i]
                        if (v.toInt() == 0) localZeros++
                        val f = v / 32768.0
                        localSq += f * f
                    }
                    synchronized(sumSqLock) { sumSq += localSq }
                    totalSamples.addAndGet(count.toLong())
                    zeroSamples.addAndGet(localZeros)
                }
                enough.countDown()
            },
            "NurseryMic failed to start",
        )

        assertTrue(enough.await(5, TimeUnit.SECONDS), "NurseryMic delivered too few chunks")
        assertEquals(MediaRecorder.AudioSource.VOICE_RECOGNITION, mic.audioSource)
        mic.stop()

        val n = totalSamples.get()
        assertTrue(n > 0)
        val rms = sqrt(synchronized(sumSqLock) { sumSq } / n)
        val db = 20.0 * log10(max(rms, 1e-6))
        val zeroPct = 100.0 * zeroSamples.get() / n
        val am = context.getSystemService(AudioManager::class.java)
        Log.i(
            "NurseryMicTest",
            "unprocessedProp=${am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)} samples=$n rms=$rms db=$db zeros=$zeroPct%",
        )

        // Must restart cleanly after stop (verifying AudioRecord and effect handles were released).
        val restarted = CountDownLatch(5)
        val chunks = AtomicInteger()
        assertTrue(
            mic.start { _, count ->
                if (count > 0) {
                    chunks.incrementAndGet()
                    restarted.countDown()
                }
            },
            "NurseryMic failed to restart",
        )
        assertTrue(restarted.await(5, TimeUnit.SECONDS), "NurseryMic delivered no chunks after restart")
        assertTrue(chunks.get() >= 5)
    }
}
