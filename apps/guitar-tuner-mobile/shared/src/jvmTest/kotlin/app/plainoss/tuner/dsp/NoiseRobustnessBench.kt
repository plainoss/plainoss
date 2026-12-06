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
        PitchFiles.useEnv()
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
        val snrs = System.getenv("TUNER_BENCH_SNRS")?.split(',')?.map { it.trim().toDouble() } ?: SNRS
        val conditions = listOf<Pair<Noise?, Double>>(null to 99.0) + noises.flatMap { n -> snrs.map { n to it } }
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
            for (snr in snrs) report.append("all noise ${snr.toInt()} dB".padEnd(22) + pool { it.first != null && it.second == snr }.row() + "\n")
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

    /**
     * Opt-in (TUNER_NET_TRACE): how well [StringNet] alone separates strings from rooms on the
     * bench's trials, without the tracker. Per room group and SNR: the share of room-only steps
     * and of note steps (0.1 to 2 s after the pluck) with p at or above each threshold, the share
     * of note steps whose pitch is within a semitone, and the share of notes that reach three
     * consecutive steps at or above the threshold with the right pitch in their first half second.
     */
    @Test
    fun netSeparation() {
        val root = dir ?: return
        if (System.getenv("TUNER_NET_TRACE") == null) return
        PitchFiles.useEnv()
        val stride = System.getenv("TUNER_BENCH_STRIDE")?.toInt() ?: 1
        val notes = loadNotes(File(root, "notes")).filterIndexed { i, _ -> i % stride == 0 }
        val noises = File(root, "noise").listFiles { f -> f.extension == "wav" }.orEmpty().sorted().map { f ->
            val (r, x) = BenchAudio.readWav(f)
            Noise(f.nameWithoutExtension, BenchAudio.upsample(x, RATE / r))
        }
        val groups = mapOf("steady" to setOf("tap", "bike", "dishes", "pink"), "voices" to setOf("talker", "babble"), "music" to setOf("music", "tv"))
        val taus = floatArrayOf(0.1f, 0.2f, 0.3f, 0.5f, 0.7f, 0.9f)
        class Tally { val room = IntArray(taus.size); var roomSteps = 0; val note = IntArray(taus.size); var noteSteps = 0; var pitched = 0; val caught = IntArray(taus.size); var notes = 0 }
        val conditions = listOf<Pair<Noise?, Double>>(null to 99.0) + noises.flatMap { n -> listOf(20.0, 5.0, 0.0).map { n to it } }
        val out = StringBuilder("StringNet separation, ${notes.size} notes; thresholds ${taus.joinToString(" ")}\n")
        val tallies = conditions.flatMap { c -> notes.indices.map { c to it } }.parallelStream().map { (c, i) ->
            val note = notes[i]
            val pluck = note.x.copyOf(minOf(note.x.size, (PLUCK_S * RATE).toInt()))
            val n = pluck.size + RATE
            val room = c.first?.let { noise ->
                val start = ((i * 7919L + noise.name.hashCode().toLong() and 0x7fffffff) % (noise.x.size - n)).toInt()
                noise.x.copyOfRange(start, start + n)
            } ?: FloatArray(n)
            val mixed = mixAfterLead(pluck, room, c.second, RATE)
            val net = StringNet(RATE)
            val t = Tally().also { it.notes = 1 }
            val run = IntArray(taus.size)
            for (k in mixed.indices) {
                if (!net.add(mixed[k])) continue
                val time = (k + 1).toDouble() / RATE - 1.0
                val p = net.stringProbability
                val right = abs(net.midi - (69.0 + 12.0 * kotlin.math.log2(note.hz / 440.0))) <= 1.0
                if (time in -0.7..-0.05) { t.roomSteps++; for (j in taus.indices) if (p >= taus[j]) t.room[j]++ }
                if (time in 0.1..2.0) { t.noteSteps++; if (right) t.pitched++; for (j in taus.indices) if (p >= taus[j]) t.note[j]++ }
                if (time in 0.0..0.5) for (j in taus.indices) { run[j] = if (p >= taus[j] && right) run[j] + 1 else 0; if (run[j] == 3) t.caught[j] = 1 }
            }
            Triple(c, i, t)
        }.toList()
        fun pct(a: Int, b: Int) = "${(100.0 * a / maxOf(b, 1)).roundToInt()}".padStart(4)
        for ((name, rooms) in listOf("clean" to setOf<String>()) + groups.toList()) for (snr in if (name == "clean") listOf(99.0) else listOf(20.0, 5.0, 0.0)) {
            val sel = tallies.filter { (c, _, _) -> c.second == snr && (if (name == "clean") c.first == null else c.first?.name in rooms) }.map { it.third }
            val rs = sel.sumOf { it.roomSteps }; val ns = sel.sumOf { it.noteSteps }; val nn = sel.sumOf { it.notes }
            out.append("${name.padEnd(7)}${snr.toInt().toString().padStart(3)}  room ${taus.indices.joinToString("") { j -> pct(sel.sumOf { it.room[j] }, rs) }}   note ${taus.indices.joinToString("") { j -> pct(sel.sumOf { it.note[j] }, ns) }}" +
                "   pitch ${pct(sel.sumOf { it.pitched }, ns)}   caught ${taus.indices.joinToString("") { j -> pct(sel.sumOf { it.caught[j] }, nn) }}\n")
        }
        for (snr in listOf(99.0, 5.0)) {
            val byNote = tallies.filter { it.first.second == snr }.groupBy { it.second }.mapValues { (_, v) -> v.sumOf { it.third.pitched }.toDouble() / v.sumOf { it.third.noteSteps } }
            out.append("pitch share by MIDI at ${snr.toInt()} dB: " + byNote.entries.groupBy { notes[it.key].midi / 6 * 6 }.toSortedMap().map { (m, v) -> "$m+ ${(100 * v.map { it.value }.average()).roundToInt()}" }.joinToString("  ") + "\n")
            out.append("worst notes at ${snr.toInt()} dB: " + byNote.entries.sortedBy { it.value }.take(14).joinToString(" ") { "${notes[it.key].name}=${(100 * it.value).roundToInt()}" } + "\n")
            val byKind = byNote.entries.groupBy { notes[it.key].name.substringBeforeLast('_') }.map { (k, v) -> "$k ${(100 * v.map { it.value }.average()).roundToInt()} (${v.size})" }
            out.append("by kind: ${byKind.joinToString("  ")}\n")
        }
        println(out)
        System.getenv("TUNER_NET_TRACE").takeIf { it.contains('/') }?.let { File(it).writeText(out.toString()) }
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
        if (System.getenv("TUNER_BENCH_ORACLE") != null && options.stringLead) tracker.guide = { seen -> if (seen > RATE + RATE / 20) note.midi else null }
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
        } + leadVariants()

        /**
         * The learned listener leads ([TrackerOptions.stringLead]): chromatic ("lead"), with the
         * string prior ("lead+recommended", fixed and matched). The thresholds are the defaults,
         * chosen on validation data; TUNER_BENCH_LEAD ("start-agree-keep", comma-separated) adds the
         * same variants at other thresholds, named "…@0.7-0.3-0.1", for sweeps.
         */
        private fun leadVariants(): List<Variant> {
            val specs = listOf<String?>(null) + System.getenv("TUNER_BENCH_LEAD")?.split(',').orEmpty().map { it.trim() }
            return specs.flatMap { spec ->
                fun lead(o: TrackerOptions): TrackerOptions {
                    val v = spec?.split('-')?.map { it.toDouble() } ?: return o.copy(stringLead = true)
                    return o.copy(stringLead = true, leadStart = v[0], leadAgree = v[1], leadKeep = v[2])
                }
                val at = if (spec == null) "" else "@$spec"
                listOf(
                    Variant("lead$at", lead(room)),
                    Variant("lead+recommended$at", lead(TrackerOptions.Recommended), Strings.Fixed),
                    Variant("lead+recommended$at-matched", lead(TrackerOptions.Recommended), Strings.Matched),
                )
            }
        }
    }
}
