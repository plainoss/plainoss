package app.plainoss.tuner.dsp

import app.plainoss.tuner.music.Pitches
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test

/**
 * Noise-robustness bench: real guitar and bass notes (NSynth) in real and assembled noise, at
 * the phones' 48 kHz, scored the way a tuner is used. Opt-in: set TUNER_BENCH_DIR to a folder
 * prepared by tools/tuner-bench/fetch.sh (notes/, noise/) and run
 *
 *   ./gradlew :shared:jvmTest --tests '*NoiseRobustnessBench*' -i
 *
 * TUNER_BENCH_VARIANTS picks variants by name (comma-separated, default all), TUNER_BENCH_NOISES
 * picks rooms by file name (default all in noise/), TUNER_BENCH_STRIDE takes every n-th note for
 * quick runs and TUNER_BENCH_OUT writes the per-trial rows as CSV.
 *
 * Variants with the string prior get strings in one of two ways. "matched" builds a standard
 * tuning around each note, so the note is always an open string: the best case, a player tuning
 * open strings that are near pitch. "fixed" uses E standard (guitar) or E A D G (bass) as the app
 * does in Auto mode, and rows split notes that are on a string from those that are not (fretted
 * notes, other tunings), which shows what the prior costs.
 *
 * Each trial is one second of room only, then the note in the room at a given SNR (note RMS
 * over its first second against the room's RMS). Hops from 0.25 s to 2 s after the pluck are
 * scored: within 5 ¢ (tuner grade) and 10 ¢ of the note's measured pitch, wrong (> 50 ¢ off),
 * octave (wrong at a harmonic or subharmonic ratio) or silent. False pitch is the share of the
 * room-only hops (0.3–0.95 s) that showed a pitch, and lock is the first time three
 * consecutive readings sit within 10 ¢.
 */
class NoiseRobustnessBench {
    private val dir = System.getenv("TUNER_BENCH_DIR")?.let(::File)

    data class Note(val name: String, val midi: Int, val hz: Double, val bass: Boolean, val x: FloatArray)
    data class Noise(val name: String, val x: FloatArray)

    enum class Strings { None, Matched, Fixed }

    data class Variant(val name: String, val options: TrackerOptions, val strings: Strings = Strings.None)

    class Score {
        var hops = 0; var c5 = 0; var c10 = 0; var wrong = 0; var octave = 0; var silent = 0
        var leadHops = 0; var leadPitched = 0
        var trials = 0; var locked = 0; var lockSum = 0.0
        fun add(o: Score) {
            hops += o.hops; c5 += o.c5; c10 += o.c10; wrong += o.wrong; octave += o.octave; silent += o.silent
            leadHops += o.leadHops; leadPitched += o.leadPitched; trials += o.trials; locked += o.locked; lockSum += o.lockSum
        }
        private fun p(n: Int, d: Int) = if (d == 0) "   -" else "${(100.0 * n / d).roundToInt()}%".padStart(4)
        fun row() = "${p(c5, hops)} ${p(c10, hops)}  ${p(wrong, hops)} ${p(octave, hops)}  ${p(silent, hops)}  ${p(leadPitched, leadHops)}  " +
            "${p(locked, trials)} ${if (locked == 0) "    -" else "%.2fs".format(lockSum / locked)}"
        fun csv() = listOf(hops, c5, c10, wrong, octave, silent, leadHops, leadPitched, trials, locked, "%.3f".format(java.util.Locale.ROOT, lockSum)).joinToString(",")
    }

    @Test
    fun noiseRobustness() {
        val root = dir ?: return
        val stride = System.getenv("TUNER_BENCH_STRIDE")?.toInt() ?: 1
        val wanted = System.getenv("TUNER_BENCH_VARIANTS")?.split(',')?.map { it.trim() }?.toSet()
        val variants = VARIANTS.filter { wanted == null || it.name in wanted }
        val rooms = System.getenv("TUNER_BENCH_NOISES")?.split(',')?.map { it.trim() }?.toSet()
        val notes = loadNotes(File(root, "notes")).filterIndexed { i, _ -> i % stride == 0 }
        val noises = File(root, "noise").listFiles { f -> f.extension == "wav" && (rooms == null || f.nameWithoutExtension in rooms) }
            .orEmpty().sorted().map { f ->
                val (r, x) = BenchAudio.readWav(f)
                require(RATE % r == 0) { "${f.name}: $r Hz does not divide $RATE Hz" }
                Noise(f.nameWithoutExtension, BenchAudio.upsample(x, RATE / r))
            }
        val conditions = listOf<Pair<Noise?, Double>>(null to 99.0) + noises.flatMap { n -> SNRS.map { n to it } }
        val out = System.getenv("TUNER_BENCH_OUT")?.let(::File)?.also { it.writeText("variant,noise,snr,note,hops,c5,c10,wrong,octave,silent,leadHops,leadPitched,trials,locked,lockSum\n") }
        val report = StringBuilder(
            "Noise robustness bench: ${notes.size} notes (${notes.count { it.bass }} bass, ${notes.count(::onFixedString)} on an E-standard string), " +
                "rooms ${noises.joinToString(" ") { it.name }}, 48 kHz\n",
        )
        val header = "                       ≤5¢  ≤10¢  wrong oct  silent false  lock  time"
        for ((name, options, strings) in variants) {
            val trials = conditions.flatMap { c -> notes.indices.map { c to it } }
            val scores = trials.parallelStream().map { (c, i) -> Triple(c, i, trial(notes[i], c.first, c.second, i, options, strings)) }.toList()
            out?.appendText(scores.joinToString("") { (c, i, s) -> "$name,${c.first?.name ?: "clean"},${c.second.toInt()},${notes[i].name},${s.csv()}\n" })
            fun pool(onString: Boolean? = null, pred: (Pair<Noise?, Double>) -> Boolean) = Score().also { t ->
                scores.filter { pred(it.first) && (onString == null || onFixedString(notes[it.second]) == onString) }.forEach { t.add(it.third) }
            }
            report.append("\n== $name ($strings strings): $options\n$header\n")
            report.append("clean".padEnd(22) + pool { it.first == null }.row() + "\n")
            for (snr in SNRS) report.append("all noise ${snr.toInt()} dB".padEnd(22) + pool { it.first != null && it.second == snr }.row() + "\n")
            for (n in noises) report.append("${n.name} 10…−5 dB".padEnd(22) + pool { it.first == n && it.second <= 10.0 }.row() + "\n")
            for (on in listOf(true, false)) {
                val label = if (on) "on-string" else "off-string"
                report.append("$label clean".padEnd(22) + pool(on) { it.first == null }.row() + "\n")
                for (snr in listOf(10.0, 5.0, 0.0)) report.append("$label ${snr.toInt()} dB".padEnd(22) + pool(on) { it.first != null && it.second == snr }.row() + "\n")
            }
        }
        println(report)
        System.getenv("TUNER_BENCH_REPORT")?.let { File(it).appendText(report.toString()) }
    }

    private fun trial(note: Note, noise: Noise?, snr: Double, seed: Int, options: TrackerOptions, strings: Strings): Score {
        val pluck = note.x.copyOf(minOf(note.x.size, (PLUCK_S * RATE).toInt()))
        val n = pluck.size + RATE
        val room = if (noise == null) FloatArray(n) else {
            val start = ((seed * 7919L + noise.name.hashCode().toLong() and 0x7fffffff) % (noise.x.size - n)).toInt()
            noise.x.copyOfRange(start, start + n)
        }
        val mixed = mixAfterLead(pluck, room, snr, RATE)
        val tracker = PitchTracker(RATE, if (note.bass) 8192 else 4096, options = options)
        tracker.targetsHz = when (strings) {
            Strings.None -> null
            Strings.Matched -> matchedTuning(note)
            Strings.Fixed -> fixedTuning(note)
        }?.map { Pitches.hz(it) }?.toDoubleArray()
        val readings = Signals.track(tracker, mixed)
        val hop = tracker.hopSize.toDouble() / RATE
        val s = Score().also { it.trials = 1 }
        var run = 0
        readings.forEachIndexed { i, r ->
            val t = (i + 1) * hop - 1.0 // reading i covers samples up to (i + 1) hops
            val hz = r.hz
            if (t in -0.7..-0.05) {
                s.leadHops++
                if (hz != null) s.leadPitched++
            }
            if (t >= 0 && s.locked == 0) {
                run = if (hz != null && abs(Pitches.cents(hz, note.hz)) <= 10) run + 1 else 0
                if (run == 3 && t <= 2.0) { s.locked = 1; s.lockSum = t }
            }
            if (t < 0.25 || t > 2.0) return@forEachIndexed
            s.hops++
            if (hz == null) { s.silent++; return@forEachIndexed }
            val c = abs(Pitches.cents(hz, note.hz))
            if (c <= 5) s.c5++
            if (c <= 10) s.c10++
            if (c > 50) {
                s.wrong++
                val ratio = if (hz > note.hz) hz / note.hz else note.hz / hz
                val k = ratio.roundToInt()
                if (k >= 2 && abs(ratio - k) < 0.035 * k) s.octave++
            }
        }
        return s
    }

    private fun fixedTuning(note: Note): List<Int> = if (note.bass) listOf(28, 33, 38, 43) else listOf(40, 45, 50, 55, 59, 64)

    private fun onFixedString(note: Note): Boolean = note.midi in fixedTuning(note)

    /** Best case: a standard tuning shifted so that this note is one of its open strings. */
    private fun matchedTuning(note: Note): List<Int> {
        val intervals = if (note.bass) listOf(0, 5, 10, 15) else listOf(0, 5, 10, 15, 19, 24)
        val lowest = if (note.bass) 28 else 40
        val j = intervals.indices.minBy { abs(note.midi - intervals[it] - lowest) }
        return intervals.map { note.midi - intervals[j] + it }
    }

    private fun loadNotes(dir: File): List<Note> =
        dir.listFiles { f -> f.extension == "wav" }.orEmpty().sorted().mapNotNull { f ->
            val midi = MIDI.find(f.name)?.groupValues?.get(1)?.toInt() ?: return@mapNotNull null
            if (midi !in 23..76) return@mapNotNull null
            val (rate, x) = BenchAudio.readWav(f)
            val hz = BenchAudio.steadyPitch(x, rate, Pitches.hz(midi)) ?: return@mapNotNull null
            Note(f.nameWithoutExtension, midi, hz, f.name.startsWith("bass"), BenchAudio.upsample(x.copyOf(minOf(x.size, (PLUCK_S * rate).toInt() + 64)), RATE / rate))
        }

    companion object {
        const val RATE = 48000
        const val PLUCK_S = 2.2
        val SNRS = listOf(20.0, 10.0, 5.0, 0.0, -5.0)
        val MIDI = Regex("""-(\d{3})-\d{3}\.wav$""")

        private val room = TrackerOptions(learnRoom = true, roomGuardDb = 6.0, roomSteadyDb = 1.5)
        private val prior = TrackerOptions(preferTargets = true, offTargetConfirmHops = 5)

        /** The shipping options and each stage on its own; see TrackerOptions for what lost. */
        val VARIANTS: List<Variant> = listOf(
            Variant("baseline", TrackerOptions()),
            Variant("recommended", TrackerOptions.Recommended, Strings.Fixed),
            Variant("recommended-matched", TrackerOptions.Recommended, Strings.Matched),
            Variant("recommended-chromatic", TrackerOptions.Recommended),
            Variant("room", room),
            Variant("prior", prior, Strings.Fixed),
            Variant("prior-matched", prior, Strings.Matched),
            Variant("recommended+start2", TrackerOptions.Recommended.copy(startConfirmHops = 2), Strings.Fixed),
        ) + listOf(2.5, 3.0, 4.0, 5.0).flatMap { s ->
            val harm = prior.copy(harmonicRescue = true, harmonicMinSalience = s)
            val both = TrackerOptions.Recommended.copy(harmonicRescue = true, harmonicMinSalience = s)
            val t = if (s % 1.0 == 0.0) s.toInt().toString() else s.toString()
            listOf(
                Variant("harm$t", harm, Strings.Fixed),
                Variant("harm$t-matched", harm, Strings.Matched),
                Variant("harm$t+room", both, Strings.Fixed),
                Variant("harm$t+room-matched", both, Strings.Matched),
            )
        } + voicingVariants()

        /**
         * The learned string gate ([StringVoicing]) in front of each tracker. The threshold is
         * [TrackerOptions.voicingThreshold]'s default, chosen on validation data; TUNER_BENCH_TAUS
         * (comma-separated) adds the same variants at other thresholds, named "…@0.3", for sweeps.
         */
        private fun voicingVariants(): List<Variant> {
            val taus = listOf<Double?>(null) + System.getenv("TUNER_BENCH_TAUS")?.split(',').orEmpty().map { it.trim().toDouble() }
            val harm = prior.copy(harmonicRescue = true, harmonicMinSalience = 3.0)
            val both = TrackerOptions.Recommended.copy(harmonicRescue = true, harmonicMinSalience = 3.0)
            return taus.flatMap { tau ->
                fun thresholds(o: TrackerOptions) = o.copy(voicingThreshold = tau ?: o.voicingThreshold)
                fun gate(o: TrackerOptions) = thresholds(o).copy(voicingGate = true)
                fun both(name: String, o: TrackerOptions): List<Variant> {
                    val n = if (tau == null) name else "$name@$tau"
                    return listOf(Variant(n, o, Strings.Fixed), Variant("$n-matched", o, Strings.Matched))
                }
                val at = if (tau == null) "" else "@$tau"
                listOf(
                    Variant("nn$at", gate(TrackerOptions())),
                    Variant("nn+check$at", gate(TrackerOptions()).copy(voicingSemitoneCheck = true)),
                    Variant("nn+check-strict$at", gate(TrackerOptions()).copy(voicingSemitoneCheck = true, voicingOctaveOk = false)),
                ) + both("nn+recommended", gate(TrackerOptions.Recommended)) +
                    both("nn+check+recommended", gate(TrackerOptions.Recommended).copy(voicingSemitoneCheck = true)) +
                    both("nn+harm3", gate(harm)) +
                    both("nn+recommended+harm3", gate(both)) +
                    // Only the rescue asks the detector; clear pitches pass as before.
                    both("nnr+harm3", thresholds(harm).copy(voicingRescueGate = true)) +
                    both("nnr+recommended+harm3", thresholds(both).copy(voicingRescueGate = true))
            }
        }
    }
}
