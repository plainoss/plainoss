package app.plainoss.tuner.dsp

import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.tone.SeededRandom
import app.plainoss.tuner.tone.ToneSynth
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Deterministic noisy rooms for the tracker: each scene is background sound that a phone on a
 * music stand would hear while a player tunes. Levels are set relative to the string by SNR.
 */
enum class NoiseScene(val label: String) {
    Pink("room (pink noise)"),
    Brown("traffic / AC rumble (brown noise)"),
    Hum50("mains hum 50 Hz + harmonics"),
    Hum60("mains hum 60 Hz + harmonics"),
    Chatter("people talking (speech-band bursts)"),
    Band("band warming up (bass, guitar, drums)");

    fun render(sampleRate: Int, seconds: Double, seed: Int = 11): FloatArray {
        val n = (seconds * sampleRate).toInt()
        val r = SeededRandom(seed)
        return when (this) {
            Pink -> pink(n, r)
            Brown -> brown(n, r)
            Hum50 -> hum(n, sampleRate, 50.0)
            Hum60 -> hum(n, sampleRate, 60.0)
            Chatter -> chatter(n, sampleRate, r)
            Band -> band(n, sampleRate, r)
        }
    }

    /** Paul Kellet's filter on white noise: −3 dB per octave. */
    private fun pink(n: Int, r: SeededRandom): FloatArray {
        var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
        return FloatArray(n) {
            val w = r.nextGaussian()
            b0 = 0.99886 * b0 + w * 0.0555179; b1 = 0.99332 * b1 + w * 0.0750759
            b2 = 0.96900 * b2 + w * 0.1538520; b3 = 0.86650 * b3 + w * 0.3104856
            b4 = 0.55000 * b4 + w * 0.5329522; b5 = -0.7616 * b5 - w * 0.0168980
            val out = b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362
            b6 = w * 0.115926
            out.toFloat()
        }
    }

    /** Leaky integrated white noise: −6 dB per octave, energy mostly below 200 Hz. */
    private fun brown(n: Int, r: SeededRandom): FloatArray {
        var y = 0.0
        return FloatArray(n) { y = 0.995 * y + 0.1 * r.nextGaussian(); y.toFloat() }
    }

    private fun hum(n: Int, rate: Int, f: Double): FloatArray = FloatArray(n) { i ->
        val t = i.toDouble() / rate
        (sin(2 * PI * f * t) + 0.5 * sin(2 * PI * 2 * f * t + 1) + 0.35 * sin(2 * PI * 3 * f * t + 2) + 0.2 * sin(2 * PI * 5 * f * t)).toFloat()
    }

    /** Band-limited noise (≈ 300–3000 Hz) gated by a syllable-rate envelope. */
    private fun chatter(n: Int, rate: Int, r: SeededRandom): FloatArray {
        var lp1 = 0.0; var lp2 = 0.0
        val a1 = 1 - exp(-2 * PI * 3000.0 / rate)
        val a2 = 1 - exp(-2 * PI * 300.0 / rate)
        return FloatArray(n) { i ->
            val w = r.nextGaussian()
            lp1 += a1 * (w - lp1)
            lp2 += a2 * (lp1 - lp2)
            val t = i.toDouble() / rate
            val env = max(0.0, sin(2 * PI * 4.3 * t) * sin(2 * PI * 0.7 * t + 1))
            ((lp1 - lp2) * env).toFloat()
        }
    }

    /** A bass on A1 and D2, a second guitar strumming a G3 chord tone, and kick/snare bursts. */
    private fun band(n: Int, rate: Int, r: SeededRandom): FloatArray {
        val out = FloatArray(n)
        fun addNote(midi: Int, startS: Double, gain: Double, seed: Int) {
            val tone = ToneSynth.pluck(Pitches.hz(midi), rate, 1.2, seed)
            val s = (startS * rate).toInt()
            for (i in tone.indices) if (s + i < n) out[s + i] += (gain * tone[i]).toFloat()
        }
        var t = 0.0
        var k = 0
        while (t * rate < n) {
            addNote(if (k % 2 == 0) 33 else 38, t, 0.9, 100 + k)
            addNote(55, t + 0.25, 0.5, 200 + k)
            // Kick: 60 Hz thump; snare: noise burst.
            val kick = (t * rate).toInt()
            for (i in 0 until rate / 8) if (kick + i < n) out[kick + i] += (0.8 * exp(-i / (rate * 0.04)) * sin(2 * PI * 60 * i / rate)).toFloat()
            val snare = ((t + 0.5) * rate).toInt()
            for (i in 0 until rate / 10) if (snare + i < n) out[snare + i] += (0.5 * exp(-i / (rate * 0.03)) * r.nextGaussian()).toFloat()
            t += 1.0
            k++
        }
        return out
    }
}

private fun pow10(x: Double): Double = kotlin.math.exp(x * kotlin.math.ln(10.0))

/** How the tracker did over the sustained part of one pluck. */
data class NoiseScore(val correct: Double, val wrong: Double, val silent: Double)

/**
 * Plucks [midi] once in [scene] at [snrDb] and scores hops between 0.25 s and 1.6 s:
 * correct = within ±[tolCents] of the true pitch, wrong = a pitch more than 50 ¢ off.
 */
fun scorePluck(
    midi: Int,
    scene: NoiseScene,
    snrDb: Double,
    rate: Int = 48000,
    window: Int = 4096,
    tolCents: Double = 5.0,
    options: TrackerOptions = TrackerOptions(),
    targets: List<Int>? = null,
): NoiseScore {
    val hz = Pitches.hz(midi)
    val seconds = 2.0
    val pluck = ToneSynth.pluck(hz, rate, seconds, seed = midi)
    // One second of room before the pluck, so an adaptive gate can learn the room first.
    val room = scene.render(rate, seconds + 1.0, seed = 31 + midi)
    val noisy = mixAfterLead(pluck, room, snrDb, rate)
    val tracker = PitchTracker(rate, window, options = options)
    tracker.targetsHz = targets?.map { Pitches.hz(it) }?.toDoubleArray()
    val readings = Signals.track(tracker, noisy)
    val hop = tracker.hopSize.toDouble() / rate
    var c = 0; var w = 0; var s = 0; var total = 0
    readings.forEachIndexed { i, r ->
        val t = i * hop - 1.0
        if (t < 0.25 || t > 1.6) return@forEachIndexed
        total++
        val f = r.hz
        when {
            f == null -> s++
            kotlin.math.abs(Pitches.cents(f, hz)) <= tolCents -> c++
            kotlin.math.abs(Pitches.cents(f, hz)) > 50 -> w++
        }
    }
    return NoiseScore(c.toDouble() / total, w.toDouble() / total, s.toDouble() / total)
}

/** One second of room only, then the pluck in the room; noise level set against the pluck. */
fun mixAfterLead(pluck: FloatArray, room: FloatArray, snrDb: Double, rate: Int): FloatArray {
    val m = minOf(pluck.size, rate)
    val sig = sqrt((0 until m).sumOf { pluck[it].toDouble() * pluck[it] } / m)
    val noi = sqrt(room.sumOf { it.toDouble() * it } / room.size).coerceAtLeast(1e-12)
    val g = sig / noi / pow10(snrDb / 20)
    return FloatArray(room.size) { i ->
        val p = if (i >= rate && i - rate < pluck.size) pluck[i - rate] else 0f
        p + (g * room[i]).toFloat()
    }
}
