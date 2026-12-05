package app.plainoss.tuner.dsp

import app.plainoss.tuner.music.Pitches
import java.io.File
import kotlin.math.abs
import kotlin.test.Test

/**
 * The tracker on real recordings, mixed with real background noise. Opt-in: point
 * TUNER_BENCH_DIR at a folder with `notes/` and `noise/` of 16-bit PCM WAV files and run
 * `./gradlew :shared:jvmTest --tests '*RecordedBench*'`. Note files must carry their MIDI
 * pitch in the name as NSynth does (`guitar_acoustic_000-040-100.wav` is MIDI 40).
 * tools/tuner-bench/fetch.sh prepares such a folder from openly licensed datasets.
 *
 * Recorded instruments are not exactly at their nominal pitch (a quarter of NSynth notes are
 * more than 7 ¢ off), so each note is scored against its own pitch, measured from its partials
 * with a long FFT. Notes whose pitch moves by more than 10 ¢ (synth glides, heavy vibrato) have
 * no single right answer and are left out.
 */
class RecordedBenchTest {
    private val dir = System.getenv("TUNER_BENCH_DIR")?.let(::File)

    @Test
    fun recordedNotesInRecordedNoise() {
        val root = dir ?: return
        val notes = File(root, "notes").listFiles { f -> f.extension == "wav" }.orEmpty().sorted()
        // The DEMAND rooms its results were first reported on; TUNER_BENCH_NOISES picks others.
        val rooms = System.getenv("TUNER_BENCH_NOISES")?.split(',')?.map { it.trim() }?.toSet() ?: setOf("PCAFETER", "STRAFFIC", "DKITCHEN")
        val noises = File(root, "noise").listFiles { f -> f.extension == "wav" && f.nameWithoutExtension in rooms }.orEmpty().sorted()
        require(notes.isNotEmpty()) { "No WAV files in ${File(root, "notes")}" }
        val steady = notes.mapNotNull { note ->
            val midi = MIDI.find(note.name)?.groupValues?.get(1)?.toInt() ?: return@mapNotNull null
            if (midi !in 23..76) return@mapNotNull null
            val (rate, x) = readWav(note)
            val early = fftPitch(x, rate, Pitches.hz(midi), 0.3) ?: return@mapNotNull null
            val late = fftPitch(x, rate, Pitches.hz(midi), 1.3) ?: return@mapNotNull null
            if (abs(Pitches.cents(late, early)) > 10) null else Triple(note, midi, 0.5 * (early + late))
        }
        val rows = mutableListOf("${steady.size} of ${notes.size} notes have a steady pitch")
        for (noise in listOf<File?>(null) + noises) for (snr in if (noise == null) listOf(99.0) else listOf(20.0, 10.0, 5.0)) {
            var correct = 0; var wrong = 0; var total = 0
            for ((note, midi, trueHz) in steady) {
                val (rate, pluck) = readWav(note)
                val room = noise?.let { n -> readWav(n).let { (nr, s) -> if (nr == rate) s else return@let null } }
                    ?: FloatArray(pluck.size + rate)
                val mixed = mixAfterLead(pluck, loop(room, pluck.size + rate), snr, rate)
                val tracker = PitchTracker(rate, if (midi < 36) 8192 else 4096)
                val readings = Signals.track(tracker, mixed)
                val hop = tracker.hopSize.toDouble() / rate
                readings.forEachIndexed { i, r ->
                    val t = i * hop - 1.0
                    if (t < 0.25 || t > 2.0) return@forEachIndexed
                    total++
                    val hz = r.hz ?: return@forEachIndexed
                    val c = abs(Pitches.cents(hz, trueHz))
                    if (c <= 10) correct++ else if (c > 50) wrong++
                }
            }
            if (total > 0) rows += "${(noise?.nameWithoutExtension ?: "clean").padEnd(28)} ${if (noise == null) "  -" else "${snr.toInt()}dB".padStart(4)}  correct ${pct(correct, total)}  wrong ${pct(wrong, total)}"
        }
        println("Recorded bench, ${notes.size} notes\n" + rows.joinToString("\n"))
    }

    private fun pct(n: Int, total: Int) = "${n * 100 / total}%".padStart(4)

    private fun loop(x: FloatArray, n: Int) = FloatArray(n) { x[it % x.size] }

    private fun fftPitch(x: FloatArray, rate: Int, nominal: Double, startS: Double) = BenchAudio.fftPitch(x, rate, nominal, startS)

    private fun readWav(f: File) = BenchAudio.readWav(f)

    private companion object {
        val MIDI = Regex("""-(\d{3})-\d{3}\.wav$""")
    }
}
