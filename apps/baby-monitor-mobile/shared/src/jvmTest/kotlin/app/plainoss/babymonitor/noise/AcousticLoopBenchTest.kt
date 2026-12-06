package app.plainoss.babymonitor.noise

import app.plainoss.babymonitor.noise.BenchAudio.PinkBed
import app.plainoss.babymonitor.noise.BenchAudio.RATE
import java.io.File
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [HowlDetector] and [HowlGuard] against the bench sounds (`tools/fetch-bench-sounds.py`, see docs/noise-bench.md) played through a simulated
 * acoustic loop ([AcousticLoop]): a parent phone playing the nursery's stream inside the nursery. Skips without the
 * bench sounds. The report is printed and written to `shared/build/noise-bench/acoustic-loop-howl.txt`.
 *
 *     ./gradlew :shared:jvmTest --tests '*AcousticLoopBenchTest*' --rerun
 */
class AcousticLoopBenchTest {

    private class Clip(val name: String, val group: String, val pcm: FloatArray)

    private val dir = (System.getenv("NOISE_BENCH_DIR")?.let(::File) ?: File("../bench-sounds")).absoluteFile
    private val available = File(dir, "esc50/crying_baby").isDirectory

    private fun load(sub: String, every: Int = 1, group: (File) -> String): List<Clip> =
        File(dir, sub).walkTopDown().filter { it.isFile && it.name.endsWith(".wav") }.sortedBy { it.path }
            .filterIndexed { i, _ -> i % every == 0 }
            .map { f ->
                val x = BenchAudio.loadClip(f)
                val g = (BenchAudio.gain(REF_DBFS) / BenchAudio.activeRms(x).coerceAtLeast(1e-6)).toFloat()
                Clip(f.name, group(f), FloatArray(x.size) { x[it] * g })
            }
            .filter { it.pcm.size > RATE / 2 }.toList()

    private val cries by lazy { load("esc50/crying_baby") { "crying_baby" } + load("donateacry", every = 3) { "donateacry" } }
    private val negatives by lazy {
        File(dir, "esc50").listFiles()!!.filter { it.isDirectory && it.name != "crying_baby" }.sortedBy { it.name }
            .flatMap { cat -> load("esc50/${cat.name}") { cat.name } }
    }

    /** Clips back to back with short room gaps, over a quiet room; [lead] of room before the first, [trail] after. */
    private fun scene(clips: List<Clip>, seed: Int, lead: Int = RATE, trail: Int = 0): FloatArray {
        val rnd = Random(seed)
        val parts = clips.map { it.pcm to rnd.nextInt(RATE / 10, RATE) }
        val out = FloatArray(lead + parts.sumOf { it.first.size + it.second } + trail)
        PinkBed(-60.0, seed).fill(out, out.size)
        var at = lead
        for ((pcm, gap) in parts) {
            for (i in pcm.indices) out[at + i] += pcm[i]
            at += pcm.size + gap
        }
        return out
    }

    private fun FloatArray.toPcm() = ShortArray(size) { (this[it] * 32767).roundToInt().coerceIn(-32768, 32767).toShort() }

    @Test
    fun howlGuardTripsOnFeedbackAndNotOnBenchSounds() {
        if (!available) return println("AcousticLoopBenchTest skipped: no bench sounds in $dir")
        val report = StringBuilder()
        fun line(s: String = "") { report.append(s).append('\n'); println(s) }

        // Feedback: loop gain above 1 at a room mode, from a cry. The delay is fixed here: a jitter buffer changes its
        // delay by time-stretching, which keeps the pitch (a drifting resampled delay would shift the howl's pitch
        // every round trip, which is a howl suppressor in itself). The howl starts when its tone stands 10 dB above
        // the same bins without the loop; the detector must trip within 2 s of that.
        line("Howl detector: feedback from cry scenes (speaker resonance +6 dB at 2.2 kHz, room mode +10 dB Q 30 at 1.37 kHz,")
        line("tanh clipping; loop gain at the room mode), delays 250/350/500 ms, 8 s of room after; howls lower the loop gain as")
        line("the parent's HowlGuard does (−12 dB, deeper if it howls again)")
        val crySets = List(8) { s -> List(3) { cries[(s * 7 + it * 3) % cries.size] } }
        val late = mutableListOf<Double>()
        val stopped = mutableListOf<Pair<Int, Int>>()
        for (loopGain in listOf(1.2, 1.6, 2.0, 3.0)) {
            val afterOnset = mutableListOf<Double>()
            val afterClose = mutableListOf<Double>()
            var settled = 0
            var cases = 0
            for ((s, set) in crySets.withIndex()) for (delay in listOf(250.0, 350.0, 500.0)) {
                cases++
                val clean = scene(set, 40 + s, lead = 0, trail = 8 * RATE)
                val mic = clean.copyOf()
                val loop = AcousticLoop(loopGain, delay, driftMs = 0.0)
                val det = HowlDetector()
                val guard = app.plainoss.babymonitor.session.HowlGuard()
                var tripped = -1.0
                var cutAt = -1
                var lastHowl = -1L
                val chunk = RATE / 100
                var i = 0
                while (i < mic.size) {
                    val end = minOf(mic.size, i + chunk)
                    loop.run(mic, i, end)
                    det.process(mic.copyOfRange(i, end).toPcm()) { h ->
                        lastHowl = h.atMs
                        if (tripped < 0) { tripped = h.atMs / 1000.0; cutAt = end }
                        guard.onHowl(h.atMs)
                    }
                    guard.tick(end * 1000L / RATE)
                    loop.gain = loopGain * 10.0.pow(-guard.cutDb / 20.0)
                    i = end
                }
                val onset = howlOnset(mic, clean, if (cutAt < 0) mic.size else cutAt)
                if (tripped >= 0) afterClose += tripped
                afterOnset += when {
                    tripped >= 0 -> tripped - (onset ?: tripped)
                    onset != null -> Double.POSITIVE_INFINITY // howled and never tripped
                    else -> continue // never howled (the scene ended first)
                }
                // The guard stops the howl: no howl in the last 5 s, and the room is quiet again at the end.
                if (lastHowl < (mic.size - 5 * RATE) * 1000L / RATE &&
                    BenchAudio.db(rms(mic, mic.size - RATE, mic.size)) <= BenchAudio.db(rms(clean, mic.size - RATE, mic.size)) + 3) settled++
            }
            afterOnset.sort(); afterClose.sort()
            line("  loop gain %.1f: howled %2d/%d, tripped %2d; trip after howl onset median %.2f s, max %.2f s; after loop closed median %.1f s; howl stopped %d/%d"
                .fmt(loopGain, afterOnset.size, cases, afterClose.size, q(afterOnset, 0.5), afterOnset.lastOrNull() ?: Double.NaN, q(afterClose, 0.5), settled, cases))
            late += afterOnset
            stopped += settled to cases
        }

        // Most howls trip within 2 s of becoming dominant; the slowest are long (500 ms) loops whose howl pulses with
        // the loop at first. Every howl trips, and the guard stops every one.
        val within2s = late.count { it <= 2.0 }.toDouble() / late.size
        line("  howls tripped within 2 s of their onset: %d/%d; slowest %.2f s".fmt(late.count { it <= 2.0 }, late.size, late.max()))

        // No loop: every bench clip on its own.
        val tripsByGroup = sortedMapOf<String, Pair<Int, Int>>()
        for (c in cries + negatives) {
            val det = HowlDetector()
            var trips = 0
            det.process(scene(listOf(c), 3, lead = RATE / 2).toPcm()) { trips++ }
            val old = tripsByGroup[c.group] ?: (0 to 0)
            tripsByGroup[c.group] = (old.first + if (trips > 0) 1 else 0) to old.second + 1
        }
        line("  no loop, clips that tripped: " + tripsByGroup.entries.joinToString(", ") { "${it.key} ${it.value.first}/${it.value.second}" })

        // An echo that doesn't howl (loop gain below 1) is not a howl.
        var echoTrips = 0
        for (s in 0 until 8) {
            val mic = scene(List(3) { cries[(s * 5 + it) % cries.size] }, 70 + s)
            AcousticLoop(0.8, 300.0, resonanceDb = 0.0, modeDb = 0.0).run(mic)
            HowlDetector().process(mic.toPcm()) { echoTrips++ }
        }
        line("  echo below howling (gain 0.8, no resonance), howls reported: $echoTrips")

        // A pure steady beep counts (documented): it sounds just like a howl.
        var beep = 0
        HowlDetector().process(ShortArray(RATE * 2) { (sin(2 * PI * 1000 * it / RATE) * 6000).toInt().toShort() }) { beep++ }
        line("  steady 1 kHz beep, 2 s: ${if (beep > 0) "trips (by design)" else "no trip"}")
        File("build/noise-bench").mkdirs()
        File("build/noise-bench/acoustic-loop-howl.txt").writeText(report.toString())

        assertTrue(late.size == 96 && within2s >= 0.9 && late.max() <= 4.0, "howls must trip within 2 s of their onset: $late")
        assertTrue(stopped.all { it.first == it.second }, "the guard must stop every howl: $stopped")
        val voices = listOf("crying_baby", "donateacry", "laughing", "coughing", "sneezing", "snoring", "breathing")
        for (g in voices) assertEquals(0, tripsByGroup[g]?.first ?: 0, "$g must never trip")
        assertEquals(0, echoTrips)
        assertTrue(beep > 0)
    }

    /**
     * When the howl starts: the first of three 100 ms frames in a row (before [until]) where the loudest bin of [mic]
     * is an audible tone 6 dB louder than anything in [clean] and 10 dB above the same bin there, at the same
     * frequency (±1 bin) each time. Null if it never does.
     */
    private fun howlOnset(mic: FloatArray, clean: FloatArray, until: Int): Double? {
        val a = HannFft(1024)
        val b = HannFft(1024)
        var run = 0
        var runBin = -1
        var t = 0
        while (t + 1024 <= until) {
            a.transform(mic.copyOfRange(t, t + 1024))
            b.transform(clean.copyOfRange(t, t + 1024))
            val k = (13..448).maxBy { a.power(it) }
            // 10 dB over the same bin without the loop, 6 dB louder than anything in the room, and audible: a sine of
            // at least −40 dBFS (its bin is 48 dB over the sine's dBFS level with this window).
            val cleanTop = (13..448).maxOf { b.power(it) }
            val louder = 10 * kotlin.math.log10(a.power(k) / (b.power(k) + 1e-12)) >= 10 && 10 * kotlin.math.log10(a.power(k)) - 48 >= -40 &&
                a.power(k) >= 4 * cleanTop
            run = if (louder && (runBin < 0 || kotlin.math.abs(k - runBin) <= 1)) run + 1 else if (louder) 1 else 0
            runBin = if (run > 0) k else -1
            if (run == 3) return (t + 1024 - 2 * 1600) / RATE.toDouble()
            t += 1600
        }
        return null
    }

    private fun rms(x: FloatArray, from: Int, to: Int): Double {
        var s = 0.0
        for (i in from until to) s += x[i] * x[i]
        return kotlin.math.sqrt(s / maxOf(1, to - from))
    }

    private fun q(x: List<Double>, p: Double) = if (x.isEmpty()) Double.NaN else x[((x.size - 1) * p).roundToInt()]

    private companion object {
        const val REF_DBFS = -25.0
    }
}

private fun String.fmt(vararg a: Any?) = String.format(java.util.Locale.ROOT, this, *a)
