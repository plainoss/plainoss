package app.plainoss.babymonitor.media

import android.content.res.AssetManager
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.plainoss.babymonitor.noise.AlertDetector
import app.plainoss.babymonitor.noise.RoomLevel
import app.plainoss.babymonitor.protocol.AlertMode
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.assertTrue

/**
 * How well each [AlertMode] alerts for what it should and stays quiet otherwise: the bundled YAMNet through LiteRT,
 * the app's own [RoomLevel] and [AlertDetector], on the clips of `tools/fetch-bench-sounds.py` (see
 * docs/noise-bench.md). They go into the test APK only with `-Pbm.benchSounds`; without them this skips.
 *
 * Each clip is resampled to 16 kHz with the app's [Resampler], set to a level (its sounding half at −25 dBFS is
 * "0 dB", a sound near the phone), and placed in a quiet room (−60 dBFS) with 3 s before and 12 s after (and 30 s
 * more before, not classified, for the room level to settle). Bed scenes put a fan recording or steady noise at
 * −40 dBFS under the whole scene and the cry 4 minutes in. A window every half second is classified as the app does,
 * and its scores and level above the room go through [AlertDetector] in each mode.
 *
 * - Cries (ESC-50, donateacry) and child sounds (FSD50K child speech, giggles, sobbing) count as found when an alert
 *   runs by 1 s after the clip ends.
 * - Everyday sounds (ESC-50) and voices and music (FSD50K adult speech, conversation, laughter, music) count as
 *   alerted when any alert starts.
 * - Beds count as alerted when an alert starts before the cry; their cry as found as above.
 */
@RunWith(AndroidJUnit4::class)
class AlertBenchTest {
    private val assets: AssetManager = InstrumentationRegistry.getInstrumentation().context.assets

    private enum class Kind { CRY, CHILD, EVERYDAY, VOICE, BED }
    /** A clip in the test APK's assets (read when its scene is made, so they never all sit in memory), or made here. */
    private class Clip(val group: String, val path: String? = null, val made: (() -> FloatArray)? = null)
    private class Job(val kind: Kind, val clip: Clip, val gainDb: Int, val bed: Clip? = null)

    /**
     * Per window (one every [AlertDetector.WINDOW_MS], window k ending at (k + 1) × that after the settling time): the
     * cry and baby-sound scores and the seconds of room level finished by its end. [leadWindow]: the first window after the clip starts.
     */
    private class Scene(val job: Job, leadS: Int, clipSamples: Int, val cry: FloatArray, val baby: FloatArray, val seconds: Array<FloatArray>) {
        val leadWindow: Int = (leadS * 1000 / AlertDetector.WINDOW_MS).toInt()
        /** The last window ending by 1 s after the clip. */
        val clipEndWindow: Int = ((leadS * 1000L + clipSamples * 1000L / RATE + 1000) / AlertDetector.WINDOW_MS).toInt() - 1
    }

    private fun at(k: Int) = (k + 1) * AlertDetector.WINDOW_MS

    @Test
    fun alertModesOnRecordedSounds() {
        val cries = load("esc50/crying_baby") { "esc50" } + load("donateacry") { "donateacry" }
        assumeTrue("no bench sounds in the test APK (build with -Pbm.benchSounds)", cries.isNotEmpty())
        val everyday = dirs("esc50").filter { it != "crying_baby" }.flatMap { cat -> load("esc50/$cat") { cat } }
        val child = CHILD_GROUPS.flatMap { g -> load("fsd50k/$g") { g } }
        val voices = VOICE_GROUPS.flatMap { g -> load("fsd50k/$g") { g } }
        val beds = load("fsd50k/fan") { "fan" } + listOf(Clip("white noise") { noise(white = true) }, Clip("pink noise") { noise(white = false) })
        val esc50Cries = cries.filter { it.group == "esc50" }

        val jobs = cries.flatMap { c -> CRY_GAINS.map { Job(Kind.CRY, c, it) } } +
            child.flatMap { c -> OTHER_GAINS.map { Job(Kind.CHILD, c, it) } } +
            everyday.flatMap { c -> OTHER_GAINS.map { Job(Kind.EVERYDAY, c, it) } } +
            voices.flatMap { c -> OTHER_GAINS.map { Job(Kind.VOICE, c, it) } } +
            beds.mapIndexed { i, b -> Job(Kind.BED, esc50Cries[i % esc50Cries.size], 0, bed = b) }
        val started = System.nanoTime()
        val threads = 4
        val pool = Executors.newFixedThreadPool(threads)
        val classifiers = List(threads) { YamnetClassifier(InstrumentationRegistry.getInstrumentation().targetContext) }
        val scenes = try {
            classifiers.forEach { assertTrue(it.start { }, "the model loads") }
            val next = java.util.concurrent.atomic.AtomicInteger()
            classifiers.map { classifier ->
                pool.submit(Callable {
                    val out = mutableListOf<Scene>()
                    while (true) {
                        val i = next.getAndIncrement()
                        if (i >= jobs.size) break
                        scene(classifier, jobs[i], seed = i)?.let { out += it }
                    }
                    out
                })
            }.flatMap { it.get() }
        } finally {
            pool.shutdown()
            classifiers.forEach { it.stop() }
        }
        val report = StringBuilder()
        fun line(s: String) { report.appendLine(s); Log.i(TAG, s) }
        fun pct(part: Int, of: Int) = "%5.1f %%".format(part * 100.0 / maxOf(of, 1))
        line("Alert bench: ${cries.size} cries, ${child.size} child sounds, ${everyday.size} everyday sounds, ${voices.size} voices and music, " +
            "${beds.size} beds; ${scenes.sumOf { it.cry.size }} windows in ${(System.nanoTime() - started) / 1_000_000_000} s")
        line("mode          cries found 0/−10/−20 dB      child sounds 0/−10      everyday 0/−10        voices, music 0/−10   bed alerts  cry on bed")
        val at0 = mutableMapOf<AlertMode, Map<Kind, Double>>()
        for (mode in AlertMode.entries) {
            fun of(kind: Kind, gain: Int) = scenes.filter { it.job.kind == kind && it.job.gainDb == gain }
            fun found(s: List<Scene>) = s.count { found(it, mode) }
            fun alerted(s: List<Scene>) = s.count { starts(it, mode).isNotEmpty() }
            val bedScenes = of(Kind.BED, 0)
            line(
                "%-12s  %s   %s   %s   %s   %s   %s".format(
                    mode.name,
                    CRY_GAINS.joinToString(" / ") { g -> of(Kind.CRY, g).let { pct(found(it), it.size) } },
                    OTHER_GAINS.joinToString(" / ") { g -> of(Kind.CHILD, g).let { pct(found(it), it.size) } },
                    OTHER_GAINS.joinToString(" / ") { g -> of(Kind.EVERYDAY, g).let { pct(alerted(it), it.size) } },
                    OTHER_GAINS.joinToString(" / ") { g -> of(Kind.VOICE, g).let { pct(alerted(it), it.size) } },
                    pct(bedScenes.count { s -> starts(s, mode).any { it < s.leadWindow } }, bedScenes.size),
                    pct(found(bedScenes), bedScenes.size),
                ),
            )
            line("  at 0 dB: " + (CHILD_GROUPS.map { g -> g to of(Kind.CHILD, 0).filter { it.job.clip.group == g }.let { s -> "found ${found(s)}/${s.size}" } } +
                (everyday.map { it.group }.distinct() + VOICE_GROUPS).mapNotNull { g ->
                    (of(Kind.EVERYDAY, 0) + of(Kind.VOICE, 0)).filter { it.job.clip.group == g }.let { s -> alerted(s).takeIf { it > 0 }?.let { g to "alerted $it/${s.size}" } }
                }).joinToString(", ") { (g, v) -> "$g $v" })
            at0[mode] = mapOf(
                Kind.CRY to found(of(Kind.CRY, 0)) * 100.0 / of(Kind.CRY, 0).size,
                Kind.CHILD to found(of(Kind.CHILD, 0)) * 100.0 / of(Kind.CHILD, 0).size,
                Kind.EVERYDAY to alerted(of(Kind.EVERYDAY, 0)) * 100.0 / of(Kind.EVERYDAY, 0).size,
                Kind.VOICE to alerted(of(Kind.VOICE, 0)) * 100.0 / of(Kind.VOICE, 0).size,
                Kind.BED to bedScenes.count { s -> starts(s, mode).any { it < s.leadWindow } } * 100.0 / bedScenes.size,
            )
        }
        val bedAlerted = scenes.filter { it.job.kind == Kind.BED }.mapNotNull { s ->
            starts(s, AlertMode.ANY_SOUND).filter { it < s.leadWindow }.takeIf { it.isNotEmpty() }?.let { w -> "${s.job.bed!!.path ?: s.job.bed.group} at ${w.joinToString { "%.1f".format(at(it) / 1000.0) }} s" }
        }
        line("  Any sound, beds that alerted: " + bedAlerted.joinToString("; ").ifEmpty { "none" })
        val crying = at0.getValue(AlertMode.CRYING)
        val baby = at0.getValue(AlertMode.BABY_SOUNDS)
        val any = at0.getValue(AlertMode.ANY_SOUND)
        // Floors a little under the numbers measured (docs/noise-bench.md), to catch regressions.
        fun check(ok: Boolean, what: String) = assertTrue(ok, "$what\n$report")
        check(crying.getValue(Kind.CRY) >= 60, "Crying finds near cries")
        check(crying.getValue(Kind.EVERYDAY) <= 3, "Crying rarely alerts for everyday sounds")
        check(crying.getValue(Kind.VOICE) <= CRYING_MAX_VOICES, "or for voices and music")
        check(baby.getValue(Kind.CRY) >= crying.getValue(Kind.CRY), "Baby sounds finds every cry Crying finds")
        check(baby.getValue(Kind.CHILD) >= BABY_MIN_CHILD, "and child sounds")
        check(baby.getValue(Kind.EVERYDAY) <= 3, "and rarely everyday sounds")
        check(baby.getValue(Kind.VOICE) <= BABY_MAX_VOICES, "and few adult voices and music")
        check(any.getValue(Kind.CRY) >= 95, "Any sound finds near cries")
        check(any.getValue(Kind.BED) <= ANY_MAX_BEDS, "and rarely alerts for a fan or steady noise")
        check(crying.getValue(Kind.BED) <= 3 && baby.getValue(Kind.BED) <= 3, "the model modes don't alert for a fan or steady noise")
    }

    /** The windows at which an alert starts in [mode]. Window k ends at (k + 1) s. */
    private fun starts(scene: Scene, mode: AlertMode): List<Int> {
        val d = AlertDetector(mode)
        return scene.cry.indices.filter { k ->
            d.add(scene.cry[k], scene.baby[k], scene.seconds[k], at(k)) == AlertDetector.Change.STARTED
        }
    }

    /** An alert runs at some window from the clip's start to 1 s after its end. */
    private fun found(scene: Scene, mode: AlertMode): Boolean {
        val d = AlertDetector(mode)
        for (k in 0..minOf(scene.clipEndWindow, scene.cry.size - 1)) {
            d.add(scene.cry[k], scene.baby[k], scene.seconds[k], at(k))
            if (k >= scene.leadWindow && d.alerting) return true
        }
        return false
    }

    /** Null for a clip under half a second (once its digital silence is trimmed). */
    private fun scene(classifier: YamnetClassifier, job: Job, seed: Int): Scene? {
        val leadS = if (job.bed != null) BED_S else LEAD_S
        val settle = RATE * SETTLE_S
        val lead = settle + RATE * leadS
        val clip = pcm(job.clip).takeIf { it.size >= RATE / 2 } ?: return null
        val x = FloatArray(lead + clip.size + RATE * TRAIL_S)
        val r = Random(seed)
        val room = 10.0.pow(ROOM_DBFS / 20) * sqrt(3.0)
        for (i in x.indices) x[i] = ((r.nextFloat() * 2 - 1) * room).toFloat()
        job.bed?.let { pcm(it) }?.let { bed ->
            val g = (10.0.pow(BED_DBFS / 20) / activeRms(bed).coerceAtLeast(1e-6)).toFloat()
            for (i in x.indices) x[i] += bed[i % bed.size] * g
        }
        val g = (10.0.pow((REF_DBFS + job.gainDb) / 20) / activeRms(clip).coerceAtLeast(1e-6)).toFloat()
        for (i in clip.indices) x[lead + i] += clip[i] * g
        for (i in x.indices) x[i] = x[i].coerceIn(-1f, 1f)

        val windows = (x.size - settle) / YamnetClassifier.HOP
        val cry = FloatArray(windows)
        val baby = FloatArray(windows)
        for (k in 0 until windows) {
            val end = settle + (k + 1) * YamnetClassifier.HOP
            val s = classifier.classifyNow(x.copyOfRange(end - YamnetClassifier.WINDOW, end))
            cry[k] = s.cry
            baby[k] = s.baby
        }
        return Scene(job, leadS, clip.size, cry, baby, roomSeconds(x, windows))
    }

    /**
     * Per window (after the settling time), the seconds of room level finished since the window before, each in dB
     * above the room's usual level, as the app's LevelMeter feeds [RoomLevel] and the engine takes its seconds.
     */
    private fun roomSeconds(x: FloatArray, windows: Int): Array<FloatArray> {
        val room = RoomLevel()
        // What the room level handed out at the end of each second (nothing while it warms up), in step with time.
        val bySecond = mutableListOf<FloatArray>()
        val frame = RATE / RoomLevel.FRAMES_PER_S
        for (f in 0 until x.size / frame) {
            var s = 0.0
            for (i in f * frame until (f + 1) * frame) s += x[i] * x[i]
            val rms = sqrt(s / frame)
            room.addFrame((if (rms < 1e-6) -120.0 else 20 * kotlin.math.log10(rms)).coerceIn(-70.0, -10.0).toFloat())
            if ((f + 1) % RoomLevel.FRAMES_PER_S == 0) bySecond += room.takeSeconds()
        }
        fun done(k: Int) = (((SETTLE_S * 1000L + at(k)) / 1000).toInt()).coerceAtMost(bySecond.size)
        return Array(windows) { k -> bySecond.subList(if (k == 0) 0 else done(k - 1), done(k)).flatMap { it.toList() }.toFloatArray() }
    }

    /** 30 s of steady noise: white, or pink (Paul Kellet's filter), like a white-noise machine. */
    private fun noise(white: Boolean): FloatArray {
        val r = Random(if (white) 7 else 8)
        var b0 = 0.0; var b1 = 0.0; var b2 = 0.0
        return FloatArray(RATE * 30) {
            val w = r.nextDouble() * 2 - 1
            if (white) (w * 0.3).toFloat() else {
                b0 = 0.99765 * b0 + w * 0.0990460; b1 = 0.96300 * b1 + w * 0.2965164; b2 = 0.57000 * b2 + w * 1.0526913
                ((b0 + b1 + b2 + w * 0.1848) * 0.1).toFloat()
            }
        }
    }

    /** Level of a clip's sounding part: the power mean of its loudest half of 20 ms frames. */
    private fun activeRms(x: FloatArray): Double {
        val frame = RATE / 50
        val rms = DoubleArray(x.size / frame) { f ->
            var s = 0.0
            for (i in f * frame until (f + 1) * frame) s += x[i] * x[i]
            s / frame
        }.sortedDescending()
        val top = rms.take(maxOf(1, rms.size / 2))
        return sqrt(top.sum() / top.size)
    }

    private fun dirs(dir: String): List<String> = (assets.list(dir) ?: emptyArray()).sorted()

    /** The clips under [dir]; FSD50K's speech and music run up to 30 s, so every clip is cut at [MAX_CLIP_S]. */
    private fun load(dir: String, group: (String) -> String): List<Clip> = walk(dir).sorted().map { Clip(group(it), path = it) }

    private fun pcm(clip: Clip): FloatArray = clip.made?.invoke() ?: trimSilence(readWav(clip.path!!)).let { if (it.size > RATE * MAX_CLIP_S) it.copyOf(RATE * MAX_CLIP_S) else it }

    private fun walk(dir: String): List<String> = (assets.list(dir) ?: emptyArray()).flatMap { name ->
        val path = "$dir/$name"
        if (name.endsWith(".wav")) listOf(path) else walk(path)
    }

    /** A 16-bit PCM WAV, mixed to mono and resampled to 16 kHz with the app's [Resampler]. */
    private fun readWav(path: String): FloatArray {
        val bytes = assets.open(path).use { it.readBytes() }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var channels = 1; var rate = 0; var bits = 0
        while (pos + 8 <= bytes.size) {
            val id = buf.getInt(pos)
            val len = buf.getInt(pos + 4)
            if (id == 0x20746d66) { // "fmt "
                channels = buf.getShort(pos + 10).toInt(); rate = buf.getInt(pos + 12); bits = buf.getShort(pos + 22).toInt()
            } else if (id == 0x61746164) { // "data"
                check(bits == 16) { "$path: $bits-bit" }
                val size = minOf(len, bytes.size - pos - 8)
                val mono = ShortArray(size / 2 / channels)
                val frames = downmixPcm16(bytes.copyOfRange(pos + 8, pos + 8 + size), size, channels, mono)
                var out = FloatArray((frames.toLong() * RATE / rate).toInt() + 1024)
                var n = 0
                Resampler(rate, RATE).process(mono, frames) { s, count ->
                    if (n + count > out.size) out = out.copyOf(maxOf(out.size * 2, n + count))
                    for (i in 0 until count) out[n++] = s[i] / 32768f
                }
                return out.copyOf(n)
            }
            pos += 8 + len + (len and 1)
        }
        error("$path: no data chunk")
    }

    /** Drops digital silence at both ends (ESC-50 pads short recordings with zeros). */
    private fun trimSilence(x: FloatArray): FloatArray {
        val eps = 2f / 32768
        var a = 0; var b = x.size
        while (a < b && kotlin.math.abs(x[a]) <= eps) a++
        while (b > a && kotlin.math.abs(x[b - 1]) <= eps) b--
        return x.copyOfRange(a, b)
    }

    private companion object {
        const val TAG = "BabyMonitor"
        const val RATE = 16_000
        const val SETTLE_S = 30
        const val LEAD_S = 3
        const val BED_S = 240
        const val TRAIL_S = 12
        const val MAX_CLIP_S = 10
        const val REF_DBFS = -25.0
        const val ROOM_DBFS = -60.0
        const val BED_DBFS = -40.0
        val CRY_GAINS = listOf(0, -10, -20)
        val OTHER_GAINS = listOf(0, -10)
        val CHILD_GROUPS = listOf("child_speech", "giggle", "sobbing")
        val VOICE_GROUPS = listOf("woman_speaking", "man_speaking", "conversation", "laughter", "music")
        /** Bounds in % at 0 dB, a little beyond what was measured (docs/noise-bench.md). */
        const val CRYING_MAX_VOICES = 3.0
        const val BABY_MIN_CHILD = 18.0
        const val BABY_MAX_VOICES = 3.0
        /** Some fan recordings switch on or pulse within the clip, and the bench loops them: 4 of 30 alerted. */
        const val ANY_MAX_BEDS = 15.0
    }
}
