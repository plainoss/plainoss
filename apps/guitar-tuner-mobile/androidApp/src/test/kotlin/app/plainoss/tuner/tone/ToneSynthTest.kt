package app.plainoss.tuner.tone

import app.plainoss.tuner.dsp.Mpm
import app.plainoss.tuner.music.Pitches
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ToneSynthTest {
    private val rate = 48000

    private fun measuredCents(signal: FloatArray, hz: Double, offset: Int): Double {
        val frame = signal.copyOfRange(offset, offset + 4096)
        val estimate = assertNotNull(Mpm(rate, 4096).detect(frame))
        return Pitches.cents(estimate.hz, hz)
    }

    @Test
    fun sineIsInTuneWithFades() {
        val hz = Pitches.hz(57)
        val tone = ToneSynth.sine(hz, rate, 1.0)
        assertEquals(rate, tone.size)
        assertTrue(abs(measuredCents(tone, hz, rate / 4)) < 1.0)
        assertEquals(0f, tone.first())
        assertTrue(abs(tone.last()) < 1e-3f)
        assertEquals(0.5f, tone.maxOf { abs(it) }, 1e-3f)
    }

    @Test
    fun pluckIsInTuneEvenForHighNotes() {
        for (hz in listOf(Pitches.hz(40), Pitches.hz(64), 1318.5)) {
            val tone = ToneSynth.pluck(hz, rate, 1.5)
            val error = measuredCents(tone, hz, rate / 5)
            assertTrue(abs(error) < 1.0, "$hz Hz: off by $error¢")
            assertEquals(0.6f, tone.maxOf { abs(it) }, 1e-4f)
            assertTrue(abs(tone.last()) < 1e-3f, "no fade-out")
        }
    }

    @Test
    fun pluckIsDeterministicPerSeed() {
        val hz = Pitches.hz(45)
        assertContentEquals(ToneSynth.pluck(hz, rate, 0.2, seed = 3), ToneSynth.pluck(hz, rate, 0.2, seed = 3))
        assertTrue(!ToneSynth.pluck(hz, rate, 0.2, seed = 3).contentEquals(ToneSynth.pluck(hz, rate, 0.2, seed = 4)))
    }
}
