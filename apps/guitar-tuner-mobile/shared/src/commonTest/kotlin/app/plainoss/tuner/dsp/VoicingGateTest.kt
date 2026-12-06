package app.plainoss.tuner.dsp

import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.tone.ToneSynth
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** [TrackerOptions.voicingGate]: the learned string detector in front of the pitch detector. */
class VoicingGateTest {
    private val gated = TrackerOptions.Recommended.copy(voicingGate = true)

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

    private fun pitchedShare(options: TrackerOptions, signal: FloatArray, rate: Int): Double {
        val readings = Signals.track(PitchTracker(rate, options = options), signal)
        return readings.count { it.hz != null }.toDouble() / readings.size
    }

    @Test
    fun cleanStringsStayWithinTwoCents() {
        for (rate in listOf(44100, 48000)) for ((window, strings) in listOf(4096 to listOf(40, 45, 50, 55, 59, 64), 8192 to listOf(28, 33, 38, 43))) {
            for (midi in strings) {
                val hz = Pitches.hz(midi)
                val tracker = PitchTracker(rate, window, options = gated)
                tracker.targetsHz = strings.map { Pitches.hz(it) }.toDoubleArray()
                val readings = Signals.track(tracker, ToneSynth.pluck(hz, rate, 2.0, seed = midi))
                val from = (0.3 * rate / tracker.hopSize).roundToInt()
                for (reading in readings.subList(from, (1.8 * rate / tracker.hopSize).roundToInt())) {
                    val error = Signals.cents(assertNotNull(reading.hz, "MIDI $midi at $rate Hz lost the pitch"), hz)
                    assertTrue(abs(error) < 2.0, "MIDI $midi at $rate Hz: off by $error¢")
                }
            }
        }
    }

    /** Not a guarantee for every tone: over a range of them, clearly fewer pitches than without the gate. */
    @Test
    fun heldTonesShowMuchLessOften() {
        var plain = 0.0
        var withGate = 0.0
        for (hz in listOf(110.0, 150.0, 220.0, 330.0, 440.0)) for (harmonics in listOf(1, 4, 10)) {
            val tone = heldTone(hz, 48000, 3.0, harmonics)
            plain += pitchedShare(TrackerOptions.Recommended, tone, 48000)
            withGate += pitchedShare(gated, tone, 48000)
        }
        assertTrue(withGate < 0.75 * plain, "held tones showed a pitch $withGate times against $plain without the gate")
    }

    @Test
    fun noRoomShowsMorePitchesThanWithoutTheGate() {
        for (scene in NoiseScene.entries) {
            val room = scene.render(48000, 6.0)
            val quiet = FloatArray(room.size) { 0.1f * room[it] }
            val plain = pitchedShare(TrackerOptions.Recommended, quiet, 48000)
            val withGate = pitchedShare(gated, quiet, 48000)
            assertTrue(withGate <= plain, "$scene: $withGate with the gate, $plain without")
        }
    }
}
