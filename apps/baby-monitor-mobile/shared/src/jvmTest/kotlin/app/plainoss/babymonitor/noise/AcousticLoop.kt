package app.plainoss.babymonitor.noise

import app.plainoss.babymonitor.noise.BenchAudio.RATE
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * The acoustic loop of a parent phone playing the nursery's stream inside the nursery: the nursery microphone hears
 * the room plus its own sound [delayMs] earlier (drifting ±[driftMs] over [driftPeriodS], like a jitter buffer),
 * played through a crude phone speaker in a room: band-pass 300 Hz–7 kHz, the speaker's resonance ([resonanceDb] at
 * [resonanceHz], Q 4), a room mode ([modeDb] at [modeHz], Q 30; where a howl starts), and soft clipping (tanh).
 * [gain] is the loop gain at the loudest frequency for small sounds; it may change while running (the parent lowering
 * its speaker).
 */
class AcousticLoop(
    var gain: Double,
    private val delayMs: Double,
    private val driftMs: Double = 30.0,
    private val driftPeriodS: Double = 40.0,
    resonanceHz: Double = 2200.0,
    resonanceDb: Double = 6.0,
    modeHz: Double = 1370.0,
    modeDb: Double = 10.0,
    private val clipAt: Double = 0.5,
) {
    private val history = FloatArray(RATE * 2)
    private var t = 0L
    private val highPass = Biquad.highPass(300.0)
    private val lowPass = Biquad.lowPass(7000.0)
    private val resonance = Biquad.peak(resonanceHz, resonanceDb, q = 4.0)
    private val mode = Biquad.peak(modeHz, modeDb, q = 30.0)
    private val filters = listOf(highPass, lowPass, resonance, mode)
    /** 1 / the filters' highest gain, so [gain] is the loop gain where it is highest. */
    private val normalise = 1 / (100..7900).maxOf { hz -> filters.fold(1.0) { g, f -> g * f.magnitude(hz.toDouble()) } }

    /** The microphone signal for [room] (what the nursery hears with no loop), sample by sample, in place. */
    fun run(room: FloatArray, from: Int = 0, to: Int = room.size) {
        for (i in from until to) {
            val d = (delayMs + driftMs * sin(2 * PI * t / (driftPeriodS * RATE))) * RATE / 1000
            val back = d.toInt()
            val frac = (d - back).toFloat()
            val a = past(back)
            val b = past(back + 1)
            var played = (a + (b - a) * frac).toDouble()
            for (f in filters) played = f.next(played)
            played = clipAt * tanh(played * gain * normalise / clipAt)
            val mic = (room[i] + played).toFloat().coerceIn(-1f, 1f)
            room[i] = mic
            history[(t % history.size).toInt()] = mic
            t++
        }
    }

    private fun past(samples: Int): Float = if (samples > t) 0f else history[((t - samples) % history.size).toInt()]

    /** RBJ cookbook biquads at 16 kHz. */
    class Biquad(private val b0: Double, private val b1: Double, private val b2: Double, private val a1: Double, private val a2: Double) {
        private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0

        fun magnitude(hz: Double): Double {
            val w = 2 * PI * hz / RATE
            fun abs2(c0: Double, c1: Double, c2: Double): Double {
                val re = c0 + c1 * cos(w) + c2 * cos(2 * w)
                val im = -c1 * sin(w) - c2 * sin(2 * w)
                return re * re + im * im
            }
            return sqrt(abs2(b0, b1, b2) / abs2(1.0, a1, a2))
        }

        fun next(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }

        companion object {
            private fun make(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) =
                Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)

            fun lowPass(hz: Double, q: Double = 1 / sqrt(2.0)): Biquad {
                val w = 2 * PI * hz / RATE; val alpha = sin(w) / (2 * q); val c = cos(w)
                return make((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + alpha, -2 * c, 1 - alpha)
            }

            fun highPass(hz: Double, q: Double = 1 / sqrt(2.0)): Biquad {
                val w = 2 * PI * hz / RATE; val alpha = sin(w) / (2 * q); val c = cos(w)
                return make((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + alpha, -2 * c, 1 - alpha)
            }

            fun peak(hz: Double, db: Double, q: Double): Biquad {
                val a = Math.pow(10.0, db / 40); val w = 2 * PI * hz / RATE; val alpha = sin(w) / (2 * q); val c = cos(w)
                return make(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a)
            }
        }
    }
}
