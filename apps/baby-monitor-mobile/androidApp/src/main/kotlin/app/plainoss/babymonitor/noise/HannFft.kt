package app.plainoss.babymonitor.noise

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Radix-2 FFT of a fixed power-of-two size with a Hann window: the spectrum of one block of audio.
 * [transform] leaves the result in [re] and [im]; [power] reads bin k. Not thread-safe.
 */
internal class HannFft(val n: Int) {
    init { require(n >= 2 && n and (n - 1) == 0) { "size must be a power of two" } }

    val re = FloatArray(n)
    val im = FloatArray(n)
    private val hann = FloatArray(n) { (0.5 - 0.5 * cos(2 * PI * it / n)).toFloat() }
    private val cosT = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
    private val sinT = FloatArray(n / 2) { -sin(2 * PI * it / n).toFloat() }
    private val bitRev = IntArray(n).also { r ->
        val bits = n.countTrailingZeroBits()
        for (i in 0 until n) {
            var v = 0
            for (b in 0 until bits) if (i and (1 shl b) != 0) v = v or (1 shl (bits - 1 - b))
            r[i] = v
        }
    }

    /** Windows the first [n] samples of [block] and transforms them. */
    fun transform(block: FloatArray) {
        for (i in 0 until n) { re[bitRev[i]] = block[i] * hann[i]; im[i] = 0f }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var start = 0
            while (start < n) {
                var t = 0
                for (k in start until start + half) {
                    val wr = cosT[t]; val wi = sinT[t]
                    val m = k + half
                    val xr = re[m] * wr - im[m] * wi
                    val xi = re[m] * wi + im[m] * wr
                    re[m] = re[k] - xr; im[m] = im[k] - xi
                    re[k] += xr; im[k] += xi
                    t += step
                }
                start += size
            }
            size *= 2
        }
    }

    fun power(k: Int): Float = re[k] * re[k] + im[k] * im[k]
}
