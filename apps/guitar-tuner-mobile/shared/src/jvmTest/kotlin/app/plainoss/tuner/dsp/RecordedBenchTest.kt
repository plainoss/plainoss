package app.plainoss.tuner.dsp

import app.plainoss.tuner.music.Pitches
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.test.Test

/**
 * The tracker on real recordings, mixed with real background noise. Opt-in: point
 * TUNER_BENCH_DIR at a folder with `notes/` and `noise/` of 16-bit PCM WAV files and run
 * `./gradlew :shared:jvmTest --tests '*RecordedBench*'`. Note files must carry their MIDI
 * pitch in the name as NSynth does (`guitar_acoustic_000-040-100.wav` is MIDI 40).
 * tools/tuner-bench/fetch.sh prepares such a folder from openly licensed datasets.
 */
class RecordedBenchTest {
    private val dir = System.getenv("TUNER_BENCH_DIR")?.let(::File)

    @Test
    fun recordedNotesInRecordedNoise() {
        val root = dir ?: return
        val notes = File(root, "notes").listFiles { f -> f.extension == "wav" }.orEmpty().sorted()
        val noises = File(root, "noise").listFiles { f -> f.extension == "wav" }.orEmpty().sorted()
        require(notes.isNotEmpty()) { "No WAV files in ${File(root, "notes")}" }
        val rows = mutableListOf<String>()
        for (noise in listOf<File?>(null) + noises) for (snr in if (noise == null) listOf(99.0) else listOf(20.0, 10.0, 5.0)) {
            var correct = 0; var wrong = 0; var total = 0
            for (note in notes) {
                val midi = MIDI.find(note.name)?.groupValues?.get(1)?.toInt() ?: continue
                if (midi !in 23..76) continue // bass B0 … guitar high E, 12th fret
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
                    val c = abs(Pitches.cents(hz, Pitches.hz(midi)))
                    if (c <= 10) correct++ else if (c > 50) wrong++
                }
            }
            if (total > 0) rows += "${(noise?.nameWithoutExtension ?: "clean").padEnd(28)} ${if (noise == null) "  -" else "${snr.toInt()}dB".padStart(4)}  correct ${pct(correct, total)}  wrong ${pct(wrong, total)}"
        }
        println("Recorded bench, ${notes.size} notes\n" + rows.joinToString("\n"))
    }

    private fun pct(n: Int, total: Int) = "${n * 100 / total}%".padStart(4)

    private fun loop(x: FloatArray, n: Int) = FloatArray(n) { x[it % x.size] }

    /** Minimal RIFF reader: 16-bit PCM, mono or first channel. */
    private fun readWav(f: File): Pair<Int, FloatArray> {
        val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var rate = 0; var channels = 1; var bits = 16
        while (pos + 8 <= b.limit()) {
            val id = String(ByteArray(4) { b.get(pos + it) })
            val size = b.getInt(pos + 4)
            if (id == "fmt ") {
                channels = b.getShort(pos + 10).toInt()
                rate = b.getInt(pos + 12)
                bits = b.getShort(pos + 22).toInt()
            } else if (id == "data") {
                require(bits == 16) { "${f.name}: only 16-bit PCM is supported" }
                val frames = size / (2 * channels)
                return rate to FloatArray(frames) { b.getShort(pos + 8 + it * 2 * channels) / 32768f }
            }
            pos += 8 + size + (size and 1)
        }
        error("${f.name}: no data chunk")
    }

    private companion object {
        val MIDI = Regex("""-(\d{3})-\d{3}\.wav$""")
    }
}
