package app.plainoss.tuner.dsp

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StringHarmonicsTest {
    private val rate = 48000
    private val window = 4096
    private val strings = doubleArrayOf(82.41, 110.0, 146.83, 196.0, 246.94, 329.63)
    private val amplitudes = listOf(0.3, 0.5, 0.4, 0.3, 0.25, 0.2, 0.15, 0.1)

    private fun frame(x: FloatArray): DoubleArray {
        val start = x.size / 2
        var mean = 0.0
        for (i in 0 until window) mean += x[start + i]
        mean /= window
        return DoubleArray(window) { x[start + it] - mean }
    }

    /** A stiff string ([b] inharmonicity) [cents] off [hz], in white noise at [snrDb]. */
    private fun string(hz: Double, b: Double, snrDb: Double): FloatArray {
        val note = Signals.partials(rate, 0.5, amplitudes) { k -> k * hz * sqrt(1.0 + b * k * k) }
        val noise = Signals.whiteNoise(rate, 0.5, Signals.rms(note) / 10.0.pow(snrDb / 20.0))
        return Signals.add(note, noise)
    }

    @Test
    fun findsAStiffStringSlightlyOutOfTuneWithinTwoCents() {
        val h = StringHarmonics(rate, window)
        for (target in strings) for (cents in listOf(-80.0, -12.0, 0.0, 7.0, 60.0)) {
            val hz = target * 2.0.pow(cents / 1200.0)
            val found = assertNotNull(h.find(frame(string(hz, 1e-4, 30.0)), strings, 4.0), "$hz Hz")
            assertTrue(abs(Signals.cents(found.hz, hz)) < 2.0, "$hz Hz read as ${found.hz}")
        }
    }

    @Test
    fun findsAStringInNoiseAsLoudAsIt() {
        val h = StringHarmonics(rate, window)
        for (target in strings) {
            val found = h.find(frame(string(target, 1e-4, 0.0)), strings, 3.0)
            assertNotNull(found)
            assertTrue(abs(Signals.cents(found.hz, target)) < 5.0, "$target Hz read as ${found.hz}")
        }
    }

    @Test
    fun noiseAloneHasNoString() {
        val h = StringHarmonics(rate, window)
        for (seed in 1..20) {
            val x = Signals.whiteNoise(rate, 0.5, 0.1, seed)
            assertNull(h.find(frame(x), strings, 2.5))
        }
    }
}
