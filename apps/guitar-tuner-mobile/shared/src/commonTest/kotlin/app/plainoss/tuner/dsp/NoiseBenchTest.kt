package app.plainoss.tuner.dsp

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The tracker in noisy rooms: six guitar strings plucked in each scene at 20, 10, 5 and 0 dB
 * SNR. The table prints with `--info`; the assertions pin what the app relies on: steady noise
 * and hum must never produce a wrong note, and the right note must win clearly.
 */
class NoiseBenchTest {
    private val strings = listOf(40, 45, 50, 55, 59, 64)

    private fun score(scene: NoiseScene, snr: Double, options: TrackerOptions = TrackerOptions.Recommended): NoiseScore {
        val s = strings.map { scorePluck(it, scene, snr, options = options, targets = strings) }
        return NoiseScore(s.sumOf { it.correct } / s.size, s.sumOf { it.wrong } / s.size, s.sumOf { it.silent } / s.size)
    }

    @Test
    fun steadyNoiseNeverGivesAWrongNote() {
        val table = StringBuilder("scene                                  SNR   correct  wrong  silent\n")
        for (scene in NoiseScene.entries) for (snr in listOf(20.0, 10.0, 5.0, 0.0)) {
            val s = score(scene, snr)
            table.append("${scene.label.padEnd(38)} ${snr.toInt().toString().padStart(3)}dB  ${pct(s.correct)}  ${pct(s.wrong)}  ${pct(s.silent)}\n")
            if (scene == NoiseScene.Band) continue // other instruments' real notes: see below
            if (snr >= 5.0) assertTrue(s.wrong <= 0.01, "$scene at $snr dB: ${pct(s.wrong)} wrong")
            if (snr >= 10.0) assertTrue(s.correct >= 0.84, "$scene at $snr dB: ${pct(s.correct)} correct")
            if (snr == 0.0) assertTrue(s.wrong <= 0.10, "$scene at 0 dB: ${pct(s.wrong)} wrong")
        }
        println(table)
    }

    /** What the app runs must be at least as good as the plain tracker in every scene. */
    @Test
    fun recommendedOptionsNeverDoWorse() {
        for (scene in NoiseScene.entries) for (snr in listOf(10.0, 5.0, 0.0)) {
            val plain = score(scene, snr, TrackerOptions())
            val rec = score(scene, snr)
            assertTrue(rec.correct >= plain.correct - 0.03, "$scene at $snr dB: ${rec.correct} correct vs ${plain.correct}")
            assertTrue(rec.wrong <= plain.wrong + 0.01, "$scene at $snr dB: ${rec.wrong} wrong vs ${plain.wrong}")
        }
    }

    @Test
    fun humIsLearnedAndRemoved() {
        for (scene in listOf(NoiseScene.Hum50, NoiseScene.Hum60)) {
            val s = score(scene, 10.0)
            assertTrue(s.correct >= 0.95 && s.wrong == 0.0, "$scene: $s")
        }
    }

    @Test
    fun aLouderStringStillWinsOverABand() {
        val s = score(NoiseScene.Band, 20.0)
        assertTrue(s.correct >= 0.7, "band at 20 dB: $s")
    }

    @Test
    fun aLoudUnclearRoomIsFlaggedNoisyButSilenceIsNot() {
        val rate = 48000
        // Pink room noise at about −26 dBFS RMS: loud, but no string in it.
        val room = NoiseScene.Pink.render(rate, 3.0).let { n ->
            val rms = Signals.rms(n)
            FloatArray(n.size) { (n[it] / rms * 0.05).toFloat() }
        }
        val noisy = Signals.track(PitchTracker(rate, 4096), room)
        assertTrue(noisy.takeLast(20).all { it.noisy && it.hz == null })
        val quiet = Signals.track(PitchTracker(rate, 4096), FloatArray(3 * rate))
        assertFalse(quiet.any { it.noisy })
    }

    private fun pct(x: Double) = "${(x * 100).toInt()}%".padStart(6)
}
