package app.plainoss.tuner.dsp

import kotlin.math.max
import kotlin.math.pow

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

    /** Number of power-spectrum bins (the zero-padded FFT size). */
    val bins: Int get() = fft.size

    /**
     * Writes r(τ) = Σ x[j]·x[j+τ] for τ in 0 until [length] into [out]. With [noisePower], that
     * learned background power spectrum times [oversubtract] is subtracted first (floored at
     * [NOISE_FLOOR] of each bin's power), so steady hum or rumble no longer shapes the
     * autocorrelation. With [compression] ≠ 1 each bin's power is raised to that exponent
     * before the inverse transform (generalized autocorrelation); [out] is then only defined up
     * to scale. [keepPower], when given, receives the power spectrum after subtraction.
     * Returns the share of the frame's power left after subtraction (1 without [noisePower]).
     */
    fun compute(
        x: DoubleArray,
        out: DoubleArray,
        noisePower: DoubleArray? = null,
        oversubtract: Double = 1.0,
        compression: Double = 1.0,
        keepPower: DoubleArray? = null,
    ): Double {
        spectrum(x)
        var before = 0.0
        var after = 0.0
        for (i in 0 until fft.size) before += re[i]
        if (noisePower != null) {
            for (i in 0 until fft.size) re[i] = max(re[i] - oversubtract * noisePower[i], NOISE_FLOOR * re[i])
        }
        for (i in 0 until fft.size) after += re[i]
        keepPower?.let { re.copyInto(it, endIndex = minOf(it.size, fft.size)) }
        if (compression != 1.0) for (i in 0 until fft.size) re[i] = re[i].pow(compression)
        fft.transform(re, im, inverse = true)
        val scale = 1.0 / fft.size
        for (tau in 0 until length) out[tau] = re[tau] * scale
        return if (before > 0.0) after / before else 0.0
    }

    /**
     * Blends the power spectrum of [x] into [noisePower] with weight [alpha] (exponential
     * average), or with [alphaDown] for bins where the new power is lower (a minimum tracker
     * when [alphaDown] > [alpha]).
     */
    fun learn(x: DoubleArray, noisePower: DoubleArray, alpha: Double, alphaDown: Double = alpha) {
        spectrum(x)
        for (i in 0 until fft.size) {
            val d = re[i] - noisePower[i]
            noisePower[i] += (if (d < 0.0) alphaDown else alpha) * d
        }
    }

    /** Leaves the power spectrum of zero-padded [x] in [re] and zeros in [im]. */
    private fun spectrum(x: DoubleArray) {
        x.copyInto(re, endIndex = length)
        re.fill(0.0, length)
        im.fill(0.0)
        fft.transform(re, im)
        for (i in 0 until fft.size) {
            re[i] = re[i] * re[i] + im[i] * im[i]
            im[i] = 0.0
        }
    }

    private companion object {
        /** Spectral floor after subtraction: keeps a trace of every bin to avoid artefacts. */
        const val NOISE_FLOOR = 0.02

        fun nextPowerOfTwo(n: Int): Int {
            var p = 1
            while (p < n) p = p shl 1
            return p
        }
    }
}
