package app.plainoss.tuner.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * In-place iterative radix-2 complex FFT of a fixed power-of-two [size]. Twiddle factors and
 * the bit-reversal permutation are precomputed, so [transform] does not allocate.
 */
class Fft(val size: Int) {
    init {
        require(size >= 2 && size and (size - 1) == 0) { "FFT size must be a power of two ≥ 2" }
    }

    private val cosTable = DoubleArray(size / 2) { cos(2.0 * PI * it / size) }
    private val sinTable = DoubleArray(size / 2) { sin(2.0 * PI * it / size) }
    private val reversed = IntArray(size).also { rev ->
        val bits = size.countTrailingZeroBits()
        for (i in 0 until size) rev[i] = reverseBits(i, bits)
    }

    /**
     * Transforms ([re], [im]) in place. The forward transform uses e^(-iωt); [inverse] uses
     * e^(+iωt). Neither direction is scaled, so a round trip multiplies by [size].
     */
    fun transform(re: DoubleArray, im: DoubleArray, inverse: Boolean = false) {
        for (i in 0 until size) {
            val j = reversed[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        val sign = if (inverse) 1.0 else -1.0
        var len = 2
        while (len <= size) {
            val half = len / 2
            val step = size / len
            var start = 0
            while (start < size) {
                for (k in 0 until half) {
                    val wr = cosTable[k * step]
                    val wi = sign * sinTable[k * step]
                    val a = start + k
                    val b = a + half
                    val xr = re[b] * wr - im[b] * wi
                    val xi = re[b] * wi + im[b] * wr
                    re[b] = re[a] - xr
                    im[b] = im[a] - xi
                    re[a] += xr
                    im[a] += xi
                }
                start += len
            }
            len *= 2
        }
    }
}

private fun reverseBits(value: Int, bits: Int): Int {
    var v = value
    var r = 0
    repeat(bits) {
        r = (r shl 1) or (v and 1)
        v = v shr 1
    }
    return r
}

/**
 * Linear (non-circular) autocorrelation of real signals of [length] samples, computed as the
 * inverse FFT of the power spectrum of the signal zero-padded to at least 2 × [length].
 */
class Autocorrelation(val length: Int) {
    private val fft = Fft(nextPowerOfTwo(2 * length))
    private val re = DoubleArray(fft.size)
    private val im = DoubleArray(fft.size)

    /** Writes r(τ) = Σ x[j]·x[j+τ] for τ in 0 until [length] into [out]. */
    fun compute(x: DoubleArray, out: DoubleArray) {
        x.copyInto(re, endIndex = length)
        re.fill(0.0, length)
        im.fill(0.0)
        fft.transform(re, im)
        for (i in 0 until fft.size) {
            re[i] = re[i] * re[i] + im[i] * im[i]
            im[i] = 0.0
        }
        fft.transform(re, im, inverse = true)
        val scale = 1.0 / fft.size
        for (tau in 0 until length) out[tau] = re[tau] * scale
    }

    private companion object {
        fun nextPowerOfTwo(n: Int): Int {
            var p = 1
            while (p < n) p = p shl 1
            return p
        }
    }
}
