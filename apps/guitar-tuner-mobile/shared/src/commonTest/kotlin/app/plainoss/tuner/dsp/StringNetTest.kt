package app.plainoss.tuner.dsp

import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.tone.ToneSynth
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.TimeSource

class StringNetTest {
    @Test
    fun featuresAndOutputsMatchPyTorch() {
        val net = StringNet(48000)
        val features = StringNetGolden.features
        val outputs = StringNetGolden.outputs
        val width = 1 + net.pitchBins
        var featureError = 0f
        var outputError = 0f
        for (s in Signals.goldenPluck()) {
            if (!net.add(s)) continue
            val step = net.steps - 1
            val at = StringNetGolden.FEATURE_STEPS.indexOf(step)
            if (at >= 0) for (b in 0 until net.fineBins) featureError = maxOf(featureError, abs(net.features[b] - features[at * net.fineBins + b]))
            outputError = maxOf(outputError, abs(net.stringLogit - outputs[step * width]))
            for (p in 0 until net.pitchBins) outputError = maxOf(outputError, abs(net.salience[p] - outputs[step * width + 1 + p]))
        }
        assertEquals(StringNetGolden.STEPS, net.steps)
        println("StringNet parity: features within $featureError, outputs within $outputError")
        assertTrue(featureError < 1e-4f, "features differ by $featureError")
        assertTrue(outputError < 1e-4f, "outputs differ by $outputError")
    }

    @Test
    fun hearsAStringAndItsNoteButNotNoise() {
        val net = StringNet(48000)
        var noise = 0f
        var pluck = 0f
        Signals.goldenPluck().forEachIndexed { i, s ->
            if (!net.add(s)) return@forEachIndexed
            if (i < 0.25 * 48000) noise = maxOf(noise, net.stringProbability)
            if (i > 0.6 * 48000) pluck = maxOf(pluck, net.stringProbability)
        }
        assertTrue(noise < 0.2f, "noise alone scored $noise")
        assertTrue(pluck > 0.8f, "the pluck scored $pluck")
        assertEquals(45.0, net.midi, 0.34) // A2
    }

    /** The bands are defined in Hz and the steps in seconds: other sample rates hear the same note. */
    @Test
    fun hearsTheSameAtOtherRates() {
        for (rate in listOf(44100, 48000, 96000)) for (midi in listOf(28, 40, 52, 64)) {
            val net = StringNet(rate)
            var best = 0f
            var heard = 0.0
            for (s in ToneSynth.pluck(Pitches.hz(midi), rate, 1.0, seed = midi)) {
                if (net.add(s) && net.stringProbability > best) { best = net.stringProbability; heard = net.midi }
            }
            assertEquals(midi.toDouble(), heard, 0.67, "MIDI $midi at $rate Hz")
            // The synthetic pluck is brighter at 96 kHz than any string the listener has heard.
            if (rate <= 48000) assertTrue(best > 0.5f, "MIDI $midi at $rate Hz scored $best")
        }
    }

    @Test
    fun resetForgets() {
        val net = StringNet(48000)
        val signal = Signals.goldenPluck()
        val first = signal.toList().mapNotNull { if (net.add(it)) net.stringLogit else null }
        net.reset()
        val second = signal.toList().mapNotNull { if (net.add(it)) net.stringLogit else null }
        assertEquals(first, second)
    }

    @Test
    fun aStepIsCheap() {
        val net = StringNet(48000)
        val signal = Signals.goldenPluck()
        repeat(3) { signal.forEach { net.add(it) } }
        val start = TimeSource.Monotonic.markNow()
        val before = net.steps
        repeat(10) { signal.forEach { net.add(it) } }
        val ms = start.elapsedNow().inWholeMicroseconds / 1000.0 / (net.steps - before)
        println("StringNet: $ms ms per step")
        assertTrue(ms < 5.0, "a step took $ms ms")
    }
}
