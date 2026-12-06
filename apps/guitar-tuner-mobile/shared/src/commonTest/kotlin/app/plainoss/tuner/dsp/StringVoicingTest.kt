package app.plainoss.tuner.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.TimeSource

class StringVoicingTest {
    /** The signal of tools/tuner-voicing/export.py: a decaying 110 Hz pluck from 0.3 s, in noise. */
    private fun goldenSignal(rate: Int = 48000, seconds: Double = 1.6): FloatArray {
        var seed = 12345L
        return FloatArray((seconds * rate).toInt()) { i ->
            seed = (seed * 1103515245L + 12345L) % 2147483648L
            var x = 0.01 * (seed / 1073741824.0 - 1.0)
            val t = i.toDouble() / rate - 0.3
            if (t >= 0) for (k in 1..6) x += 0.2 / k * exp(-1.5 * t) * sin(2.0 * PI * 110.0 * k * t)
            x.toFloat()
        }
    }

    @Test
    fun featuresAndOutputsMatchPyTorch() {
        val voicing = StringVoicing(48000)
        val expectedFeatures = StringVoicingGolden.features
        val expectedLogits = StringVoicingGolden.logits
        val outputs = 1 + StringVoicing.CLASSES
        var featureError = 0f
        var logitError = 0f
        for (s in goldenSignal()) {
            if (!voicing.add(s)) continue
            val step = voicing.steps - 1
            val at = StringVoicingGolden.FEATURE_STEPS.indexOf(step)
            if (at >= 0) for (b in 0 until StringVoicing.BANDS) {
                featureError = maxOf(featureError, abs(voicing.features[b] - expectedFeatures[at * StringVoicing.BANDS + b]))
            }
            for (i in 0 until outputs) logitError = maxOf(logitError, abs(voicing.logits[i] - expectedLogits[step * outputs + i]))
        }
        assertEquals(StringVoicingGolden.STEPS, voicing.steps)
        println("StringVoicing parity: features within $featureError, logits within $logitError")
        assertTrue(featureError < 1e-4f, "features differ by $featureError")
        assertTrue(logitError < 1e-4f, "logits differ by $logitError")
    }

    @Test
    fun hearsAStringButNotNoise() {
        val voicing = StringVoicing(48000)
        var silence = 0f
        var pluck = 0f
        goldenSignal().forEachIndexed { i, s ->
            if (!voicing.add(s)) return@forEachIndexed
            if (i < 0.25 * 48000) silence = maxOf(silence, voicing.stringProbability)
            if (i > 0.6 * 48000) pluck = maxOf(pluck, voicing.stringProbability)
        }
        assertTrue(silence < 0.2f, "noise alone scored $silence")
        assertTrue(pluck > 0.8f, "the pluck scored $pluck")
        assertEquals(45, voicing.semitone) // A2

    }

    @Test
    fun sameBandsAtOtherRates() {
        val voicing = StringVoicing(44100)
        assertEquals(3763, voicing.windowSize)
        assertEquals(941, voicing.hopSize)
        var pluck = 0f
        goldenSignal(44100).forEachIndexed { i, s -> if (voicing.add(s) && i > 0.6 * 44100) pluck = maxOf(pluck, voicing.stringProbability) }
        assertTrue(pluck > 0.8f, "the pluck scored $pluck at 44.1 kHz")
    }

    @Test
    fun aStepIsCheap() {
        val voicing = StringVoicing(48000)
        val signal = goldenSignal()
        repeat(3) { signal.forEach { voicing.add(it) } } // warm up
        val start = TimeSource.Monotonic.markNow()
        val before = voicing.steps
        repeat(10) { signal.forEach { voicing.add(it) } }
        val ms = start.elapsedNow().inWholeMicroseconds / 1000.0 / (voicing.steps - before)
        println("StringVoicing: $ms ms per step")
        assertTrue(ms < 5.0, "a step took $ms ms")
    }
}
