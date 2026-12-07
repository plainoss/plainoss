package app.plainoss.tuner.dsp

import app.plainoss.tuner.music.Pitches
import java.io.DataOutputStream
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test

/**
 * Opt-in: writes the scenes of docs/string-listener.html. With TUNER_BENCH_DIR (see
 * tools/tuner-bench/fetch.sh) and TUNER_SCENES_OUT set, each scene is written as a WAV file and
 * a JSON file with, per 21 ms step, what the previous tracker ([TrackerOptions.Recommended]) and
 * the listener-led one ([TrackerOptions.StringLed]) showed, the listener's string probability
 * and heard pitch, and the listener's input bands. A scene is laid out as a bench trial: one
 * second of the room, then the note in the room. tools/tuner-voicing/make_doc.py builds the page.
 */
class ListenerScenes {
    private class Scene(val name: String, val room: String?, val snr: Double, val note: Boolean = true)

    @Test
    fun writeScenes() {
        val root = System.getenv("TUNER_BENCH_DIR")?.let(::File) ?: return
        val out = System.getenv("TUNER_SCENES_OUT")?.let(::File) ?: return
        out.mkdirs()
        val rate = NoiseRobustnessBench.RATE
        val file = File(root, "notes/${System.getenv("TUNER_SCENES_NOTE") ?: "guitar_acoustic_014-045-100"}.wav")
        val midi = NoiseRobustnessBench.MIDI.find(file.name)!!.groupValues[1].toInt()
        val (noteRate, raw) = BenchAudio.readWav(file)
        val hz = BenchAudio.steadyPitch(raw, noteRate, Pitches.hz(midi))!!
        val pluck = BenchAudio.upsample(raw, rate / noteRate).let { it.copyOf(minOf(it.size, (NoiseRobustnessBench.PLUCK_S * rate).toInt())) }
        val scenes = listOf(
            Scene("quiet", null, 99.0),
            Scene("dishes-0", "dishes", 0.0),
            Scene("talker-0", "talker", 0.0),
            Scene("music-0", "music", 0.0),
            Scene("talker-5below", "talker", -5.0),
            Scene("talker-alone", "talker", 0.0, note = false),
            Scene("music-alone", "music", 0.0, note = false),
        )
        for ((k, scene) in scenes.withIndex()) {
            val n = pluck.size + rate
            val room = scene.room?.let { name ->
                val (r, x) = BenchAudio.readWav(File(root, "noise/$name.wav"))
                val up = BenchAudio.upsample(x, rate / r)
                val start = ((k * 7919L + name.hashCode().toLong() and 0x7fffffff) % (up.size - n)).toInt()
                up.copyOfRange(start, start + n)
            } ?: FloatArray(n)
            val mixed = mixAfterLead(pluck, room, scene.snr, rate)
            if (!scene.note) for (i in mixed.indices) mixed[i] -= if (i >= rate && i - rate < pluck.size) pluck[i - rate] else 0f
            val strings = listOf(40, 45, 50, 55, 59, 64).map { Pitches.hz(it) }.toDoubleArray()
            fun shown(options: TrackerOptions) = Signals.track(PitchTracker(rate, 4096, options = options).also { it.targetsHz = strings }, mixed).map { it.hz }
            val before = shown(TrackerOptions.Recommended)
            val after = shown(TrackerOptions.StringLed)
            val net = StringNet(rate)
            val p = ArrayList<Float>()
            val heard = ArrayList<Double>()
            val bands = ArrayList<FloatArray>()
            for (s in mixed) if (net.add(s)) { p += net.stringProbability; heard += net.midi; bands += net.features.copyOf(net.fineBins) }
            fun f(v: Double?) = if (v == null) "null" else String.format(Locale.ROOT, "%.2f", v)
            File(out, "${scene.name}.json").writeText(
                """{"name":"${scene.name}","room":${scene.room?.let { "\"$it\"" }},"snr":${scene.snr},"note":${scene.note},"noteHz":${f(hz)},"step":${net.hopSize.toDouble() / rate},""" +
                    """"before":[${before.joinToString(",", transform = ::f)}],"after":[${after.joinToString(",", transform = ::f)}],""" +
                    """"p":[${p.joinToString(",") { f(it.toDouble()) }}],"heard":[${heard.joinToString(",", transform = ::f)}],""" +
                    """"firstMidi":${net.firstMidi},"bands":[${bands.joinToString(",") { b -> "[" + b.joinToString(",") { String.format(Locale.ROOT, "%.1f", it) } + "]" }}]}""",
            )
            writeWav(File(out, "${scene.name}.wav"), mixed, rate)
        }
    }

    private fun writeWav(file: File, x: FloatArray, rate: Int) {
        val gain = 0.9f / (x.maxOf { abs(it) }.coerceAtLeast(1e-6f))
        DataOutputStream(file.outputStream().buffered()).use { o ->
            fun le32(v: Int) = o.writeInt(Integer.reverseBytes(v))
            fun le16(v: Int) = o.writeShort(java.lang.Short.reverseBytes(v.toShort()).toInt())
            o.writeBytes("RIFF"); le32(36 + 2 * x.size); o.writeBytes("WAVEfmt "); le32(16); le16(1); le16(1); le32(rate); le32(2 * rate); le16(2); le16(16)
            o.writeBytes("data"); le32(2 * x.size)
            for (s in x) le16((s * gain * 32767).roundToInt())
        }
    }
}
