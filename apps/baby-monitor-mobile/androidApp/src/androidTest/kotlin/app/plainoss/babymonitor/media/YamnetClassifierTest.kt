package app.plainoss.babymonitor.media

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.plainoss.babymonitor.noise.ClassifierScores
import app.plainoss.babymonitor.noise.AlertDetector
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Loads the bundled YAMNet through LiteRT on the device and checks it tells a cry from silence. */
@RunWith(AndroidJUnit4::class)
class YamnetClassifierTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val classifier = YamnetClassifier(context)

    @After
    fun tearDown() = classifier.stop()

    @Test
    fun cryScoresHighAndSilenceLow() {
        assertTrue(classifier.start { }, "the model loads")
        val silence = classifier.classifyNow(FloatArray(YamnetClassifier.WINDOW))
        val quietRoom = Random(1).let { r -> classifier.classifyNow(FloatArray(YamnetClassifier.WINDOW) { (r.nextFloat() * 2 - 1) * 0.001f }) }
        // A cry's score depends on where its bursts fall in the window, as with a real cry: take the best of a few.
        val cry = synthCry(RATE * 6)
        val cryScores = (0..(cry.size - YamnetClassifier.WINDOW) step RATE / 4).map { start ->
            classifier.classifyNow(cry.copyOfRange(start, start + YamnetClassifier.WINDOW))
        }
        val best = cryScores.maxBy { it.cry }
        Log.i("BabyMonitor", "YAMNet silence=$silence room=$quietRoom cry best=$best all=${cryScores.map { "%.2f".format(it.cry) }}")
        assertTrue(silence.cry < 0.05f, "silence isn't a cry: $silence")
        assertTrue(quietRoom.cry < 0.05f, "a quiet room isn't a cry: $quietRoom")
        assertTrue(best.cry >= AlertDetector.CRY_THRESHOLD, "a cry-like sound reaches the alert line: $best")
    }

    @Test
    fun feedingAudioReportsAboutTwoWindowsPerSecond() {
        val got = mutableListOf<ClassifierScores>()
        val latch = CountDownLatch(6)
        assertTrue(classifier.start { synchronized(got) { got += it }; latch.countDown() })
        // 3.5 s of quiet room in 20 ms chunks, as the microphone delivers it.
        val r = Random(2)
        val chunk = ShortArray(320)
        repeat(175) {
            for (i in chunk.indices) chunk[i] = ((r.nextFloat() * 2 - 1) * 30).toInt().toShort()
            classifier.feed(chunk, chunk.size)
            Thread.sleep(5)
        }
        assertTrue(latch.await(10, TimeUnit.SECONDS), "six windows classified")
        Thread.sleep(300)
        assertEquals(6, synchronized(got) { got.size }, "a window every half second once the first 0.975 s are in")
        assertTrue(got.all { it.cry < 0.05f }, "a quiet room never looks like a cry: $got")
    }

    /**
     * A synthetic cry: ~1 s voiced bursts around 450 Hz with a rising-falling pitch, vibrato and jitter, breathy noise,
     * shaped by three formants. Tuned against YAMNet offline (a clean harmonic tone alone scores as music).
     */
    private fun synthCry(n: Int): FloatArray {
        val r = Random(1)
        val burst = 1.0; val gap = 0.35
        val src = FloatArray(n)
        var phase = 0.0
        var drift = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            val ib = t % (burst + gap)
            drift += r.nextGaussian()
            val f0 = 450 * (1 + 0.25 * sin(PI * min(ib / burst, 1.0))) + 15 * sin(2 * PI * 5.5 * t)
            phase += 2 * PI * f0 * (1 + 0.024 * drift / kotlin.math.sqrt(i + 1.0)) / RATE
            var v = 0.0
            for (h in 1 until 20) v += sin(h * phase) / h.toDouble().pow(0.8)
            src[i] = (v + 0.2 * r.nextGaussian()).toFloat()
        }
        val voiced = FloatArray(n)
        for ((f, q, g) in listOf(Triple(1100.0, 5.0, 1.0), Triple(2600.0, 6.0, 0.6), Triple(4000.0, 7.0, 0.3))) {
            val y = bandPass(src, f, q)
            for (i in 0 until n) voiced[i] += (y[i] * g).toFloat()
        }
        var peak = 0f
        for (i in 0 until n) {
            val ib = (i.toDouble() / RATE) % (burst + gap)
            val env = if (ib < burst) min(ib / 0.05, (burst - ib) / 0.08).coerceIn(0.0, 1.0) else 0.0
            voiced[i] = (voiced[i] * env).toFloat()
            peak = maxOf(peak, abs(voiced[i]))
        }
        return FloatArray(n) { voiced[it] / peak * 0.3f }
    }

    private fun bandPass(x: FloatArray, f: Double, q: Double): DoubleArray {
        val w = 2 * PI * f / RATE
        val al = sin(w) / (2 * q)
        val a0 = 1 + al; val a1 = -2 * cos(w); val a2 = 1 - al
        val y = DoubleArray(x.size)
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        for (i in x.indices) {
            val o = (al * x[i] - al * x2 - a1 * y1 - a2 * y2) / a0
            x2 = x1; x1 = x[i].toDouble(); y2 = y1; y1 = o; y[i] = o
        }
        return y
    }

    private fun Random.nextGaussian(): Double {
        // Box–Muller.
        val u = nextDouble().coerceAtLeast(1e-12)
        return kotlin.math.sqrt(-2 * kotlin.math.ln(u)) * cos(2 * PI * nextDouble())
    }

    private companion object {
        const val RATE = 16_000
    }
}
