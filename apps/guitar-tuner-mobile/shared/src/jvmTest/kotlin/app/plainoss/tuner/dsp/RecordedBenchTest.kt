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
        val noises = File(root, "noise").listFiles { f -> f.extension == "wav" }.orEmpty().sorted()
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

    /** Pitch from partials 1–6 in a one-second Hann-windowed FFT starting at [startS]. */
    private fun fftPitch(x: FloatArray, rate: Int, nominal: Double, startS: Double): Double? {
        val n = 1 shl 16
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        val start = (startS * rate).toInt()
        if (start + rate > x.size) return null
        for (i in 0 until rate) re[i] = x[start + i] * (0.5 - 0.5 * kotlin.math.cos(2 * Math.PI * i / rate))
        Fft(n).transform(re, im)
        val power = DoubleArray(n / 2) { re[it] * re[it] + im[it] * im[it] }
        val estimates = (1..6).mapNotNull { k ->
            val lo = (nominal * k * Math.pow(2.0, -0.6 / 12) * n / rate).toInt()
            val hi = (nominal * k * Math.pow(2.0, 0.6 / 12) * n / rate).toInt()
            if (hi + 1 >= n / 2) return@mapNotNull null
            val b = (lo..hi).maxBy { power[it] }
            val (a, c, d) = Triple(kotlin.math.ln(power[b - 1] + 1e-30), kotlin.math.ln(power[b] + 1e-30), kotlin.math.ln(power[b + 1] + 1e-30))
            (b + 0.5 * (a - d) / (a - 2 * c + d)) * rate / n / k
        }.sorted()
        return estimates.getOrNull(estimates.size / 2)
    }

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
