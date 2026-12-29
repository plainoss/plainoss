package app.plainoss.tuner.tone

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Reference tones as mono float samples in -1..1. */
object ToneSynth {
    private const val SINE_AMPLITUDE = 0.5
    private const val PLUCK_PEAK = 0.6
    private const val SINE_FADE_SECONDS = 0.015
    private const val PLUCK_FADE_SECONDS = 0.03
    /** Time for the pluck's fundamental to decay by 60 dB. */
    private const val PLUCK_T60_SECONDS = 4.0

    /** A sine at [hz] with amplitude 0.5 and 15 ms fades at both ends. */
    fun sine(hz: Double, sampleRate: Int, seconds: Double): FloatArray {
        val n = (seconds * sampleRate).roundToInt()
        val fade = SINE_FADE_SECONDS * sampleRate
        val step = 2.0 * PI * hz / sampleRate
        return FloatArray(n) { i ->
            val envelope = min(1.0, min(i, n - 1 - i) / fade)
            (SINE_AMPLITUDE * envelope * sin(step * i)).toFloat()
        }
    }

    /**
     * A plucked string at [hz] (Karplus–Strong): a burst of [seed]ed noise circulates in a delay
     * loop with a two-point average (½ sample delay) and a first-order allpass that supplies the
     * fractional remainder of the period exactly at [hz], so high notes stay in tune. Normalised
     * to a 0.6 peak with a 30 ms fade-out.
     */
    fun pluck(hz: Double, sampleRate: Int, seconds: Double, seed: Int = 1): FloatArray {
        val period = sampleRate / hz
        val delay = floor(period - 0.5 - 0.1).toInt()
        require(delay >= 2) { "$hz Hz is too high for $sampleRate Hz" }
        // Allpass phase delay d at ω: C = sin(ω(1-d)/2) / sin(ω(1+d)/2).
        val fraction = period - 0.5 - delay
        val omega = 2.0 * PI * hz / sampleRate
        val c = sin(omega * (1 - fraction) / 2) / sin(omega * (1 + fraction) / 2)
        val loopGain = 10.0.pow(-3.0 / (PLUCK_T60_SECONDS * hz))

        val random = SeededRandom(seed)
        val line = DoubleArray(delay) { random.nextSigned() }
        val mean = line.average()
        for (i in line.indices) line[i] -= mean

        val out = FloatArray((seconds * sampleRate).roundToInt())
        var pos = 0
        var previous = 0.0
        var allpassIn = 0.0
        var allpassOut = 0.0
        var peak = 0.0
        for (i in out.indices) {
            val s = line[pos]
            val averaged = 0.5 * (s + previous)
            previous = s
            allpassOut = c * averaged + allpassIn - c * allpassOut
            allpassIn = averaged
            line[pos] = loopGain * allpassOut
            pos = if (pos + 1 == delay) 0 else pos + 1
            out[i] = s.toFloat()
            peak = maxOf(peak, abs(s))
        }
        val fade = (PLUCK_FADE_SECONDS * sampleRate).toInt()
        val scale = if (peak > 0.0) PLUCK_PEAK / peak else 0.0
        for (i in out.indices) {
            val envelope = min(1.0, (out.size - 1 - i).toDouble() / fade)
            out[i] = (out[i] * scale * envelope).toFloat()
        }
        return out
    }
}

/** Small deterministic xorshift32 generator, identical on every platform. */
internal class SeededRandom(seed: Int) {
    private var state = if (seed == 0) 0x9E3779B9.toInt() else seed

    fun nextInt(): Int {
        var x = state
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        state = x
        return x
    }

    /** Uniform in [-1, 1). */
    fun nextSigned(): Double = nextInt() / 2147483648.0

    /** Standard normal sample (Box–Muller). */
    fun nextGaussian(): Double {
        val u1 = (nextInt().toUInt().toDouble() + 1.0) / 4294967297.0
        val u2 = nextInt().toUInt().toDouble() / 4294967296.0
        return sqrt(-2.0 * ln(u1)) * sin(2.0 * PI * u2)
    }
}
