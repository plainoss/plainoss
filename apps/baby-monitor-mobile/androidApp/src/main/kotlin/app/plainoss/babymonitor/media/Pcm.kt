package app.plainoss.babymonitor.media

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Little-endian 16-bit PCM bytes (interleaved channels) to mono samples, averaging the channels. */
fun downmixPcm16(bytes: ByteArray, length: Int, channels: Int, out: ShortArray = ShortArray(length / 2 / channels)): Int {
    require(channels >= 1)
    val frames = length / 2 / channels
    require(out.size >= frames) { "output too small" }
    var b = 0
    for (f in 0 until frames) {
        var sum = 0
        for (c in 0 until channels) {
            sum += ((bytes[b + 1].toInt() shl 8) or (bytes[b].toInt() and 0xff)).toShort().toInt()
            b += 2
        }
        out[f] = (sum / channels).toShort()
    }
    return frames
}

/**
 * Streaming sample-rate converter for mono 16-bit audio (the nursery microphone: 48 or 44.1 kHz to 16 kHz).
 *
 * A windowed-sinc low-pass (Blackman, cut-off at 45 % of the lower rate) removes everything the output can't
 * represent, then output samples are read off the filtered signal by linear interpolation. Not a mastering-grade
 * resampler, but alias-free enough for loudness detection and cheap: about 2 × [taps] multiply-adds per output
 * sample. Keeps its history between calls, so it can be fed buffers of any size. Not thread-safe.
 */
class Resampler(val inRate: Int, val outRate: Int, private val taps: Int = 63) {
    init {
        require(inRate > 0 && outRate > 0)
        require(taps % 2 == 1) { "odd tap count keeps the filter symmetric" }
    }

    private val passthrough = inRate == outRate
    private val step = inRate.toDouble() / outRate
    private val kernel: FloatArray = lowPass(min(inRate, outRate) * 0.45 / inRate, taps)

    // History: the last (taps - 1) input samples plus anything not consumed yet.
    private var buf = FloatArray(4096)
    private var len = taps - 1 // starts with silence so the filter has a full window
    private var t = (taps - 1).toDouble() // next output position in buffer coordinates

    /** Converts [count] samples of [input] and hands the converted samples (if any yet) to [sink]. */
    fun process(input: ShortArray, count: Int, sink: (ShortArray, Int) -> Unit) {
        if (count <= 0) return
        if (passthrough) {
            sink(input, count)
            return
        }
        if (len + count > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, len + count))
        for (i in 0 until count) buf[len + i] = input[i].toFloat()
        len += count

        val out = ShortArray(((len - t) / step).toInt() + 2)
        var n = 0
        while (true) {
            val i0 = floor(t).toInt()
            if (i0 + 1 >= len) break
            val frac = (t - i0).toFloat()
            val a = filtered(i0)
            val b = filtered(i0 + 1)
            val v = a + (b - a) * frac
            out[n++] = v.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            t += step
        }
        // Drop what no future output needs.
        val keepFrom = (floor(t).toInt() - (taps - 1)).coerceAtLeast(0)
        if (keepFrom > 0) {
            buf.copyInto(buf, 0, keepFrom, len)
            len -= keepFrom
            t -= keepFrom
        }
        if (n > 0) sink(out, n)
    }

    /** Low-passed input sample at buffer index [i] (needs [taps] - 1 samples of history). */
    private fun filtered(i: Int): Float {
        var acc = 0f
        val start = i - (taps - 1)
        for (k in 0 until taps) acc += kernel[k] * buf[start + k]
        return acc
    }

    fun reset() {
        len = taps - 1
        buf.fill(0f, 0, len)
        t = (taps - 1).toDouble()
    }

    companion object {
        /** Blackman-windowed sinc with [cutoff] in cycles per sample, normalised to unity gain at DC. */
        fun lowPass(cutoff: Double, taps: Int): FloatArray {
            val m = taps - 1
            val h = DoubleArray(taps) { n ->
                val x = n - m / 2.0
                val sinc = if (x == 0.0) 2 * cutoff else sin(2 * PI * cutoff * x) / (PI * x)
                val w = 0.42 - 0.5 * cos(2 * PI * n / m) + 0.08 * cos(4 * PI * n / m)
                sinc * w
            }
            val sum = h.sum()
            return FloatArray(taps) { (h[it] / sum).toFloat() }
        }
    }
}
