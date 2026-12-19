package app.plainoss.tuner.dsp

import app.plainoss.tuner.music.Pitches
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MpmTest {
    private val rates = listOf(44100, 48000)

    private fun windowFor(hz: Double) = if (hz < 50.0) 8192 else 4096

    /** Detects the pitch of [signal] from a frame starting at [offset]. */
    private fun detect(signal: FloatArray, sampleRate: Int, windowSize: Int, offset: Int = 0): PitchEstimate {
        val frame = signal.copyOfRange(offset, offset + windowSize)
        return assertNotNull(Mpm(sampleRate, windowSize).detect(frame), "no pitch detected")
    }

    @Test
    fun sinesAcrossTheRangeWithinHalfACent() {
        // Guitar E2..E4, 5-string bass B0, bass E1, ukulele A4, and E6.
        val notes = listOf(40, 45, 50, 55, 59, 64, 23, 28, 69, 88)
        val offsets = listOf(0.0, 1.0, -1.0, 5.0, -5.0, 20.0, -20.0)
        var worst = 0.0
        for (rate in rates) for (midi in notes) for (offset in offsets) {
            val hz = Pitches.hz(midi + offset / 100.0)
            val window = windowFor(hz)
            val signal = Signals.sine(hz, rate, (window + 100.0) / rate)
            val error = Signals.cents(detect(signal, rate, window, offset = 37).hz, hz)
            worst = max(worst, abs(error))
            assertTrue(abs(error) < 0.5, "MIDI $midi $offset¢ at $rate Hz: off by $error¢")
        }
        println("Worst sine error: $worst cents")
    }

    @Test
    fun weakFundamentalWithStrongSecondHarmonicKeepsTheOctave() {
        val stacks = listOf(
            listOf(0.2, 1.0, 0.1, 0.3),
            listOf(0.2, 1.0, 0.15, 0.3, 0.1),
            listOf(0.2, 1.0, 0.0, 0.5, 0.0, 0.2),
        )
        for (rate in rates) for (midi in listOf(40, 45, 50, 55, 59, 64)) for (amplitudes in stacks) {
            val hz = Pitches.hz(midi)
            val signal = Signals.harmonics(hz, rate, 0.2, amplitudes)
            val error = Signals.cents(detect(signal, rate, 4096).hz, hz)
            assertTrue(abs(error) < 1.0, "MIDI $midi $amplitudes at $rate Hz: off by $error¢")
        }
    }

    @Test
    fun missingFundamentalStillGivesE2() {
        val hz = Pitches.hz(40)
        for (rate in rates) {
            for (amplitudes in listOf(listOf(0.0, 1.0, 1.0, 1.0, 1.0, 1.0), listOf(0.0, 1.0 / 2, 1.0 / 3, 1.0 / 4, 1.0 / 5, 1.0 / 6))) {
                val signal = Signals.harmonics(hz, rate, 0.2, amplitudes)
                val error = Signals.cents(detect(signal, rate, 4096).hz, hz)
                assertTrue(abs(error) < 1.0, "$amplitudes at $rate Hz: off by $error¢")
            }
        }
    }

    @Test
    fun inharmonicStringWithinTwoCents() {
        val hz = Pitches.hz(40)
        val b = 5e-4
        val partialHz = { k: Int -> k * hz * sqrt(1.0 + b * k * k) }
        val amplitudes = (1..8).map { 1.0 / (it * it) }
        for (rate in rates) {
            val signal = Signals.partials(rate, 0.2, amplitudes, partialHz)
            val error = Signals.cents(detect(signal, rate, 4096).hz, partialHz(1))
            assertTrue(abs(error) < 2.0, "at $rate Hz: off by $error¢")
        }
    }

    @Test
    fun silenceHasNoPitch() {
        kotlin.test.assertNull(Mpm(44100, 4096).detect(FloatArray(4096)))
    }
}
