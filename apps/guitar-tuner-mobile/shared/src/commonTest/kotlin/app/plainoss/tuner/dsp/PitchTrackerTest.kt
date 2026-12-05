package app.plainoss.tuner.dsp

import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.tone.ToneSynth
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PitchTrackerTest {
    private val rate = 44100

    @Test
    fun pluckedGuitarStringsConvergeAfterTheAttack() {
        for (rate in listOf(44100, 48000)) for (midi in listOf(40, 45, 50, 55, 59, 64)) {
            val hz = Pitches.hz(midi)
            val tracker = PitchTracker(rate)
            val readings = Signals.track(tracker, ToneSynth.pluck(hz, rate, 2.0, seed = midi))
            val settled = readings.drop((0.3 * rate / tracker.hopSize).roundToInt())
                .take((1.5 * rate / tracker.hopSize).roundToInt())
            for (reading in settled) {
                val reported = assertNotNull(reading.hz, "MIDI $midi at $rate Hz lost the pitch")
                val error = Signals.cents(reported, hz)
                assertTrue(abs(error) < 2.0, "MIDI $midi at $rate Hz: off by $error¢")
            }
        }
    }

    @Test
    fun noiseAndSilenceHaveNoPitch() {
        val tracker = PitchTracker(rate)
        val noise = Signals.whiteNoise(rate, 2.0, rms = 0.1)
        assertTrue(Signals.track(tracker, noise).all { it.hz == null }, "noise produced a pitch")
        tracker.reset()
        val silence = Signals.track(tracker, FloatArray(rate))
        assertTrue(silence.all { it.hz == null && it.levelDb <= -100f }, "silence produced a pitch")
    }

    @Test
    fun sineInNoiseAt15DbSnrWithinThreeCents() {
        for (midi in listOf(40, 45, 57, 64, 69)) {
            val hz = Pitches.hz(midi)
            val sine = Signals.sine(hz, rate, 2.0)
            val noiseRms = Signals.rms(sine) / 10.0.pow(15.0 / 20.0)
            val tracker = PitchTracker(rate)
            val readings = Signals.track(tracker, Signals.add(sine, Signals.whiteNoise(rate, 2.0, noiseRms, seed = midi)))
            for (reading in readings.drop(10)) {
                val reported = assertNotNull(reading.hz, "MIDI $midi lost the pitch")
                val error = Signals.cents(reported, hz)
                assertTrue(abs(error) < 3.0, "MIDI $midi: off by $error¢")
            }
        }
    }

    @Test
    fun levelIsTheHopRms() {
        val tracker = PitchTracker(rate)
        val reading = Signals.track(tracker, Signals.sine(440.0, rate, 0.5)).last()
        assertEquals(20 * log10(0.5 / kotlin.math.sqrt(2.0)), reading.levelDb.toDouble(), 0.1)
    }

    @Test
    fun switchingNotesNeverReportsAThirdNote() {
        val e2 = Pitches.hz(40)
        val a2 = Pitches.hz(45)
        val tracker = PitchTracker(rate)
        val first = Signals.track(tracker, Signals.sine(e2, rate, 1.0))
        val second = Signals.track(tracker, Signals.sine(a2, rate, 1.0))
        for (reading in first + second) {
            val reported = reading.hz ?: continue
            assertTrue(
                abs(Signals.cents(reported, e2)) < 50 || abs(Signals.cents(reported, a2)) < 50,
                "reported unrelated $reported Hz",
            )
        }
        assertTrue(abs(Signals.cents(first.last().hz!!, e2)) < 0.5)
        val switchedAt = second.indexOfFirst { it.hz != null && abs(Signals.cents(it.hz!!, a2)) < 50 }
        assertTrue(switchedAt in 0..5, "switched to A2 after $switchedAt hops")
        for (reading in second.drop(switchedAt)) {
            assertTrue(abs(Signals.cents(reading.hz!!, a2)) < 50, "fell back from A2")
        }
        assertTrue(abs(Signals.cents(second.last().hz!!, a2)) < 0.5)
    }

    @Test
    fun singleOutliersAreRejected() {
        val e2 = Pitches.hz(40)
        val tracker = PitchTracker(rate)
        val hop = tracker.hopSize
        val signal = Signals.sine(e2, rate, 2.0)
        // One hop-sized burst of another note in the middle of a steady E2.
        val burst = Signals.sine(Pitches.hz(48), rate, hop.toDouble() / rate)
        burst.copyInto(signal, 40 * hop)
        var worst = 0.0
        for (reading in Signals.track(tracker, signal).drop(10)) {
            worst = max(worst, abs(Signals.cents(assertNotNull(reading.hz), e2)))
        }
        assertTrue(worst < 50, "outlier moved the reading by $worst¢")
    }

    @Test
    fun holdsTheLastPitchForAboutASecond() {
        val tracker = PitchTracker(rate)
        val sounding = Signals.track(tracker, Signals.sine(Pitches.hz(45), rate, 1.0))
        val last = assertNotNull(sounding.last().hz)
        val after = Signals.track(tracker, FloatArray(2 * rate))
        val held = after.takeWhile { it.hz == last }.size
        val hopsPerSecond = rate.toDouble() / tracker.hopSize
        assertTrue(held in (0.9 * hopsPerSecond).toInt()..(1.1 * hopsPerSecond).toInt(), "held for $held hops")
        assertTrue(after.drop(held).all { it.hz == null }, "pitch came back after the hold")
    }

    @Test
    fun resetClearsTheHeldPitch() {
        val tracker = PitchTracker(rate)
        Signals.track(tracker, Signals.sine(Pitches.hz(45), rate, 0.5))
        tracker.reset()
        assertNull(Signals.track(tracker, FloatArray(tracker.hopSize)).single().hz)
    }

    @Test
    fun processReturnsNullUntilAHopCompletes() {
        val tracker = PitchTracker(rate)
        assertNull(tracker.process(FloatArray(tracker.hopSize - 1)))
        assertNotNull(tracker.process(FloatArray(10), count = 1))
    }

    private val standard = listOf(40, 45, 50, 55, 59, 64)

    private fun recommended(window: Int = 4096) = PitchTracker(rate, window, options = TrackerOptions.Recommended).also {
        it.targetsHz = standard.map { m -> Pitches.hz(m) }.toDoubleArray()
    }

    @Test
    fun recommendedOptionsKeepCleanStringsWithinTwoCents() {
        for (midi in standard) {
            val hz = Pitches.hz(midi)
            val tracker = recommended()
            val readings = Signals.track(tracker, ToneSynth.pluck(hz, rate, 2.0, seed = midi))
            for (reading in readings.drop((0.3 * rate / tracker.hopSize).roundToInt()).take((1.5 * rate / tracker.hopSize).roundToInt())) {
                val error = Signals.cents(assertNotNull(reading.hz, "MIDI $midi lost the pitch"), hz)
                assertTrue(abs(error) < 2.0, "MIDI $midi: off by $error¢")
            }
        }
    }

    @Test
    fun aSteadyRoomIsLearnedSoAQuietStringIsHeard() {
        // A string at 0 dB SNR in pink room noise: the plain tracker mostly loses it, learning the
        // room first gets it back.
        fun correct(options: TrackerOptions) = standard.sumOf { scorePluck(it, NoiseScene.Pink, 0.0, rate = rate, options = options, targets = standard).correct } / standard.size
        val plain = correct(TrackerOptions())
        val learned = correct(TrackerOptions.Recommended)
        assertTrue(learned >= plain + 0.15, "learned room $learned vs plain $plain")
    }

    @Test
    fun aBriefOffTargetSoundIsIgnoredButASteadyOneStillShows() {
        // C3 sits two or more semitones from every standard string.
        val c3 = Pitches.hz(48)
        val hop = 1024
        val brief = recommended()
        val burst = Signals.track(brief, Signals.sine(c3, rate, 3.0 * hop / rate) + FloatArray(rate))
        assertTrue(burst.all { it.hz == null }, "a three-hop burst showed a pitch")
        // A long retune from far away still shows the note, a few hops later than a string would.
        val steady = Signals.track(recommended(), Signals.sine(c3, rate, 1.0))
        val shown = steady.indexOfFirst { it.hz != null }
        assertTrue(shown in 4..8, "steady C3 shown after $shown hops")
        assertTrue(abs(Signals.cents(steady.last().hz!!, c3)) < 1.0)
        // A string's own note still starts at once.
        assertEquals(0, Signals.track(recommended(), Signals.sine(Pitches.hz(45), rate, 0.5)).indexOfFirst { it.hz != null })
    }

    @Test
    fun aNearTargetPeriodWinsOverAStrongerOffTargetOne() {
        // E2 string with a louder C3 tone from elsewhere in the room.
        val e2 = Pitches.hz(40)
        val frame = Signals.add(
            Signals.harmonics(e2, rate, 0.1, listOf(0.5, 0.3, 0.2, 0.1)),
            Signals.harmonics(Pitches.hz(48), rate, 0.1, listOf(0.6, 0.3)),
        ).copyOf(4096)
        val targets = standard.map { Pitches.hz(it) }.toDoubleArray()
        val plain = Mpm(rate, 4096).detect(frame)
        val preferring = assertNotNull(Mpm(rate, 4096, options = TrackerOptions(preferTargets = true)).detect(frame, targets))
        assertTrue(abs(Signals.cents(preferring.hz, e2)) < 5.0, "chose ${preferring.hz} Hz (plain chose ${plain?.hz})")
    }
}
