package app.plainoss.tuner.dsp

import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.tone.ToneSynth
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StringNetTest {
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
}
