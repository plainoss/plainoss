package app.plainoss.tuner.dsp

import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.tone.ToneSynth
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** [TrackerOptions.stringLead]: the learned listener names the note, the tracker measures it. */
class StringLeadTest {
    private val lead = TrackerOptions.Recommended.copy(stringLead = true)

    /** A plucked string whose pitch glides from [fromHz] to [toHz] over the first 80 % (a peg being turned). */
    private fun glide(fromHz: Double, toHz: Double, rate: Int, seconds: Double): FloatArray {
        var phase = 0.0
        return FloatArray((seconds * rate).toInt()) { i ->
            val t = i.toDouble() / rate
            phase += 2.0 * PI * fromHz * (toHz / fromHz).pow(min(1.0, t / (0.8 * seconds))) / rate
            var s = 0.0
            for (k in 1..8) s += sin(k * phase) / k * exp(-t * (0.8 + 0.3 * k))
            (0.3 * s).toFloat()
        }
    }

    /** A sung or whistled note: harmonics with a slow attack and vibrato, held, not decaying. */
    private fun heldTone(hz: Double, rate: Int, seconds: Double, harmonics: Int): FloatArray {
        var phase = 0.0
        return FloatArray((seconds * rate).toInt()) { i ->
            val t = i.toDouble() / rate
            phase += 2.0 * PI * hz * (1.0 + 0.02 * sin(2.0 * PI * 5.5 * t)) / rate
            var s = 0.0
            for (k in 1..harmonics) s += sin(k * phase) / k
            (0.2 * min(1.0, t / 0.15) * s).toFloat()
        }
    }

    private fun pitched(options: TrackerOptions, signal: FloatArray, rate: Int): Int =
        Signals.track(PitchTracker(rate, options = options), signal).count { it.hz != null }

    @Test
    fun cleanStringsStayWithinTwoCents() {
        StringNetWeights.tensors
        val cases = buildList {
            for (rate in listOf(44100, 48000)) {
                for ((window, strings) in listOf(4096 to listOf(40, 45, 50, 55, 59, 64), 8192 to listOf(28, 33, 38, 43))) {
                    for (midi in strings) add(Triple(rate, window to strings, midi))
                }
            }
        }
        cases.parallelStream().forEach { (rate, ws, midi) ->
            val (window, strings) = ws
            val hz = Pitches.hz(midi)
            val tracker = PitchTracker(rate, window, options = lead)
            tracker.targetsHz = strings.map { Pitches.hz(it) }.toDoubleArray()
            val readings = Signals.track(tracker, ToneSynth.pluck(hz, rate, 2.0, seed = midi))
            val from = (0.3 * rate / tracker.hopSize).roundToInt()
            for (reading in readings.subList(from, (1.8 * rate / tracker.hopSize).roundToInt())) {
                val error = Signals.cents(assertNotNull(reading.hz, "MIDI $midi at $rate Hz lost the pitch"), hz)
                assertTrue(abs(error) < 2.0, "MIDI $midi at $rate Hz: off by $error¢")
            }
        }
    }

    /**
     * Chromatic, no strings known: a string far from pitch being tuned up is followed all the way.
     * (No further than 100 ¢: the signal starts without a pluck, and at 100 Hz, 165 ¢ under this
     * string, the tracker would take it for mains hum.)
     */
    @Test
    fun followsAStringBeingTuned() {
        val hz = Pitches.hz(45)
        for ((from, to) in listOf(-40.0 to 10.0, 60.0 to 0.0, -100.0 to 0.0)) {
            val seconds = 2.5
            val tracker = PitchTracker(48000, options = lead)
            val readings = Signals.track(tracker, glide(hz * 2.0.pow(from / 1200.0), hz * 2.0.pow(to / 1200.0), 48000, seconds))
            readings.forEachIndexed { i, reading ->
                val t = (i + 1) * tracker.hopSize / 48000.0
                if (t < 0.4 || t > seconds - 0.1) return@forEachIndexed
                // The smoothing lags a moving pitch by about 100 ms.
                val expected = from + (to - from) * min(1.0, (t - 0.1) / (0.8 * seconds))
                val shown = Signals.cents(assertNotNull(reading.hz, "$from → $to ¢: no pitch at $t s"), hz)
                assertTrue(abs(shown - expected) < 6.0, "$from → $to ¢ at $t s: shows $shown¢, the string is at $expected¢")
            }
        }
    }

    /** The same string plucked again 60 ¢ higher while the first note still shows: the reading moves at once. */
    @Test
    fun aRetunedStringPluckedAgainShowsItsNewPitch() {
        val hz = Pitches.hz(50)
        val first = ToneSynth.pluck(hz * 2.0.pow(-80.0 / 1200.0), 48000, 1.0, seed = 3)
        val second = ToneSynth.pluck(hz * 2.0.pow(-20.0 / 1200.0), 48000, 1.5, seed = 4)
        val tracker = PitchTracker(48000, options = lead)
        val readings = Signals.track(tracker, first + second)
        val at = { seconds: Double -> Signals.cents(assertNotNull(readings[(seconds * 48000 / tracker.hopSize).roundToInt()].hz), hz) }
        assertEquals(-80.0, at(0.8), 2.0)
        assertEquals(-20.0, at(1.25), 2.0)
        assertEquals(-20.0, at(2.2), 2.0)
    }

    /**
     * A held tone with a clear period has the listener in doubt (0.1 to 0.3), which passes
     * [TrackerOptions.leadAgree] part of the time; a stricter setting shows none.
     */
    @Test
    fun heldTonesShowFarLessPitch() {
        StringNetWeights.tensors
        val cases = listOf(110.0, 150.0, 220.0, 330.0, 440.0).flatMap { hz ->
            listOf(1, 4, 10).map { harmonics -> hz to harmonics }
        }
        val counts = cases.parallelStream().map { (hz, harmonics) ->
            val tone = heldTone(hz, 48000, 3.0, harmonics)
            Triple(
                pitched(TrackerOptions.Recommended, tone, 48000),
                pitched(lead, tone, 48000),
                pitched(lead.copy(leadAgree = 0.4), tone, 48000),
            )
        }.toList()
        val plain = counts.sumOf { it.first }
        val led = counts.sumOf { it.second }
        val strict = counts.sumOf { it.third }
        assertTrue(plain > 1000, "the plain tracker should show these tones, it showed $plain readings")
        assertTrue(led < plain / 2, "held tones showed $led readings against $plain without the listener")
        assertEquals(0, strict, "held tones with a strict listener")
    }

    @Test
    fun noRoomShowsMorePitchesThanWithoutTheListener() {
        StringNetWeights.tensors
        NoiseScene.entries.parallelStream().forEach { scene ->
            val room = scene.render(48000, 6.0)
            val quiet = FloatArray(room.size) { 0.1f * room[it] }
            val plain = pitched(TrackerOptions.Recommended, quiet, 48000)
            val led = pitched(lead, quiet, 48000)
            assertTrue(led <= plain, "$scene: $led readings with the listener, $plain without")
        }
    }
}
