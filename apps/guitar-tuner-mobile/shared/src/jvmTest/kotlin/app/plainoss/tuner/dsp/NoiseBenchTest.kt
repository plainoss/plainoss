package app.plainoss.tuner.dsp

import java.util.concurrent.ConcurrentHashMap
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The tracker in noisy rooms: six guitar strings plucked in each scene at 20, 10, 5 and 0 dB
 * SNR. The table prints with `--info`; the assertions pin what the app relies on: steady noise
 * and hum must never produce a wrong note, and the right note must win clearly.
 *
 * Kept in jvmTest: pure-Kotlin DSP simulations are ~10x slower on unoptimized Kotlin/Native
 * debug binaries, and JVM covers the same platform-independent tracker code.
 */
class NoiseBenchTest {
    private data class ScoreKey(val scene: NoiseScene, val snr: Double, val options: TrackerOptions, val targets: List<Int>?)

    private companion object {
        val strings = listOf(40, 45, 50, 55, 59, 64)

        /** The plain tracker, the app in chromatic mode (no strings) and the app tuning strings. */
        val configs = listOf(
            "plain" to (TrackerOptions() to null),
            "chromatic" to (TrackerOptions.Recommended to null),
            "strings" to (TrackerOptions.Recommended to strings),
        )

        val scores: Map<ScoreKey, NoiseScore> by lazy {
            // Decode shared read-only weights once before parallel evaluation.
            StringNetWeights.tensors
            val keys = buildList {
                for ((_, config) in configs) {
                    for (scene in NoiseScene.entries) {
                        for (snr in listOf(20.0, 10.0, 5.0, 0.0)) {
                            add(ScoreKey(scene, snr, config.first, config.second))
                        }
                    }
                }
            }
            val results = ConcurrentHashMap<ScoreKey, NoiseScore>(keys.size)
            keys.parallelStream().forEach { key ->
                val s = strings.map { scorePluck(it, key.scene, key.snr, options = key.options, targets = key.targets) }
                results[key] = NoiseScore(
                    s.sumOf { it.correct } / s.size,
                    s.sumOf { it.wrong } / s.size,
                    s.sumOf { it.silent } / s.size,
                )
            }
            results
        }
    }

    private fun score(scene: NoiseScene, snr: Double, options: TrackerOptions = TrackerOptions.Recommended, targets: List<Int>? = strings): NoiseScore =
        scores[ScoreKey(scene, snr, options, targets)] ?: run {
            val s = strings.map { scorePluck(it, scene, snr, options = options, targets = targets) }
            NoiseScore(s.sumOf { it.correct } / s.size, s.sumOf { it.wrong } / s.size, s.sumOf { it.silent } / s.size)
        }

    @Test
    fun steadyNoiseNeverGivesAWrongNote() {
        val table = StringBuilder("config     scene                                  SNR   correct  wrong  silent\n")
        for ((name, config) in configs) for (scene in NoiseScene.entries) for (snr in listOf(20.0, 10.0, 5.0, 0.0)) {
            val s = score(scene, snr, config.first, config.second)
            table.append("${name.padEnd(10)} ${scene.label.padEnd(38)} ${snr.toInt().toString().padStart(3)}dB  ${pct(s.correct)}  ${pct(s.wrong)}  ${pct(s.silent)}\n")
            if (scene == NoiseScene.Band) continue // other instruments' real notes: see below
            if (snr >= 5.0) assertTrue(s.wrong <= 0.01, "$name $scene at $snr dB: ${pct(s.wrong)} wrong")
            if (snr >= 10.0) assertTrue(s.correct >= 0.84, "$name $scene at $snr dB: ${pct(s.correct)} correct")
            if (snr == 0.0) assertTrue(s.wrong <= 0.10, "$name $scene at 0 dB: ${pct(s.wrong)} wrong")
        }
        println(table)
    }

    /** What the app runs must be at least as good as the plain tracker in every scene. */
    @Test
    fun recommendedOptionsNeverDoWorse() {
        for (scene in NoiseScene.entries) for (snr in listOf(10.0, 5.0, 0.0)) {
            val plain = score(scene, snr, TrackerOptions(), null)
            for (targets in listOf(null, strings)) {
                val rec = score(scene, snr, targets = targets)
                val label = if (targets == null) "chromatic" else "strings"
                assertTrue(rec.correct >= plain.correct - 0.03, "$label $scene at $snr dB: ${rec.correct} correct vs ${plain.correct}")
                assertTrue(rec.wrong <= plain.wrong + 0.01, "$label $scene at $snr dB: ${rec.wrong} wrong vs ${plain.wrong}")
            }
        }
    }

    @Test
    fun humIsLearnedAndRemoved() {
        for ((name, config) in configs) for (scene in listOf(NoiseScene.Hum50, NoiseScene.Hum60)) {
            val s = score(scene, 10.0, config.first, config.second)
            assertTrue(s.correct >= 0.95 && s.wrong == 0.0, "$name $scene: $s")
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
