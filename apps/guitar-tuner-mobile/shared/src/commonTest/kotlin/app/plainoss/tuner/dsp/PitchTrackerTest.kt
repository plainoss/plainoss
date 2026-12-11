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
        fun correct(options: TrackerOptions) = standard.sumOf { scorePluck(it, NoiseScene.Pink, 0.0, rate = rate, options = options).correct } / standard.size
        val plain = correct(TrackerOptions())
        val learned = correct(TrackerOptions.Recommended.copy(preferTargets = false, offTargetConfirmHops = 0))
        assertTrue(learned >= plain + 0.15, "learned room $learned vs plain $plain")
    }

    @Test
    fun aBriefOffTargetSoundIsIgnoredButASteadyOneStillShows() {
        // C3 sits two or more semitones from every standard string.
        val c3 = Pitches.hz(48)
        val brief = recommended()
        val hop = brief.hopSize
        val burst = Signals.track(brief, Signals.sine(c3, rate, 3.0 * hop / rate) + FloatArray(rate))
        assertTrue(burst.all { it.hz == null }, "a three-hop burst showed a pitch")
        // A long retune from far away still shows the note, a few hops later than a string would.
        val steady = Signals.track(recommended(), Signals.sine(c3, rate, 1.0))
        val shown = steady.indexOfFirst { it.hz != null }
        // A string's own note starts at once (its first hop is the partial first frame).
        val string = Signals.track(recommended(), Signals.sine(Pitches.hz(45), rate, 0.5)).indexOfFirst { it.hz != null }
        assertTrue(string <= 1, "A2 shown after $string hops")
        assertTrue(shown - string in 4..6, "steady C3 shown after $shown hops")
        assertTrue(abs(Signals.cents(steady.last().hz!!, c3)) < 1.0)
    }

    @Test
    fun notesBetweenStringsAreNotPulledToAStringByAnUndertone() {
        // Clean notes away from every string (a slack new string, a big retune): the key maxima
        // at two and three periods sit near E2/A2/D3 but are the same sound.
        for (hz in listOf(165.0, 170.0, 225.0, 280.0, 300.0)) {
            val tracker = PitchTracker(48000, options = TrackerOptions.Recommended).also {
                it.targetsHz = standard.map { m -> Pitches.hz(m) }.toDoubleArray()
            }
            val readings = Signals.track(tracker, Signals.harmonics(hz, 48000, 1.0, listOf(0.5, 0.4, 0.3, 0.25, 0.2, 0.15)))
            val shown = readings.mapNotNull { it.hz }
            assertTrue(shown.isNotEmpty(), "$hz Hz never shown")
            for (f in shown) assertTrue(abs(Signals.cents(f, hz)) < 1.0, "$hz Hz shown as $f Hz")
        }
    }

    @Test
    fun aRoomThatGetsLouderIsLearnedAgain() {
        // A quiet room is learned first; then a fan starts, about 16 dB louder. After a steady
        // while the fan is learned too, so a string at 0 dB over it is heard better than without.
        val r = 48000
        val quiet = NoiseScene.Pink.render(r, 3.0, seed = 3).let { n -> FloatArray(n.size) { (n[it] * 0.002).toFloat() } }
        val fan = NoiseScene.Pink.render(r, 6.0, seed = 4).let { n -> FloatArray(n.size) { (n[it] * 0.013).toFloat() } }
        val string = ToneSynth.pluck(Pitches.hz(45), r, 2.0, seed = 45)
        val fanRms = Signals.rms(fan)
        val stringRms = Signals.rms(string.copyOf(r))
        val signal = quiet + FloatArray(fan.size) { i ->
            val t = i - 4 * r
            fan[i] + if (t >= 0 && t < string.size) (string[t] * fanRms / stringRms).toFloat() else 0f
        }
        fun clearHops(options: TrackerOptions): Int {
            val tracker = PitchTracker(r, options = options)
            val readings = Signals.track(tracker, signal)
            val from = (7.0 * r / tracker.hopSize).toInt()
            return readings.drop(from).take((1.5 * r / tracker.hopSize).toInt()).count { it.hz != null && abs(Signals.cents(it.hz!!, Pitches.hz(45))) < 5 }
        }
        val room = TrackerOptions.Recommended.copy(preferTargets = false, offTargetConfirmHops = 0)
        val learned = clearHops(room)
        val notLearned = clearHops(TrackerOptions())
        assertTrue(learned > notLearned + 10, "learned room: $learned hops, plain: $notLearned")
    }

    @Test
    fun quietPlucksDownToMinus60DbAreTracked() {
        val targetRms = 10.0.pow(-60.0 / 20.0)
        for (options in listOf(TrackerOptions(), TrackerOptions.StringLed)) {
            for (midi in listOf(40, 45, 55, 64)) {
                val hz = Pitches.hz(midi)
                val raw = ToneSynth.pluck(hz, 48000, 2.0, seed = midi)
                val rms = Signals.rms(raw.copyOf(48000))
                val scale = (targetRms / rms).toFloat()
                val quiet = FloatArray(raw.size) { raw[it] * scale }
                val tracker = PitchTracker(48000, options = options).also {
                    it.targetsHz = standard.map { m -> Pitches.hz(m) }.toDoubleArray()
                }
                val readings = Signals.track(tracker, quiet)
                val settled = readings.drop((0.35 * 48000 / tracker.hopSize).roundToInt())
                    .take((1.0 * 48000 / tracker.hopSize).roundToInt())
                val good = settled.count { it.hz != null && abs(Signals.cents(it.hz!!, hz)) < 2.0 }
                assertTrue(good >= settled.size * 3 / 4, "options=${options.stringLead} MIDI $midi at -60 dBFS: only $good/${settled.size} accurate hops")
            }
        }
    }

    @Test
    fun belowGateSignalsAndQuietRoomNoiseProduceNoPitch() {
        val belowGate = Signals.sine(440.0, 48000, 1.0, amplitude = 10.0.pow(-70.0 / 20.0) * kotlin.math.sqrt(2.0))
        assertTrue(Signals.track(PitchTracker(48000), belowGate).all { it.hz == null }, "signal below GATE_DB produced a pitch")

        val quietNoise = NoiseScene.Pink.render(48000, 3.0, seed = 99).let { n ->
            val rms = Signals.rms(n)
            val scale = (10.0.pow(-60.0 / 20.0) / rms).toFloat()
            FloatArray(n.size) { n[it] * scale }
        }
        val readings = Signals.track(PitchTracker(48000, options = TrackerOptions.StringLed), quietNoise)
        assertTrue(readings.all { it.hz == null && !it.noisy }, "quiet room noise produced a pitch or noisy flag")
    }
}
