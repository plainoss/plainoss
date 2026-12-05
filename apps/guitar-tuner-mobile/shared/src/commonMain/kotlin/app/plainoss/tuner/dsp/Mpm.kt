package app.plainoss.tuner.dsp

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A single-frame pitch estimate. [clarity] is the NSDF peak height, 1 for a perfectly periodic frame. */
data class PitchEstimate(val hz: Double, val clarity: Double)

/**
 * McLeod Pitch Method (McLeod & Wyvill, "A smarter way to find pitch", 2005) on frames of
 * [windowSize] raw samples (no window function: the NSDF normalises the overlap itself).
 *
 * The normalised square difference function n(τ) = 2r(τ)/m(τ) is built from an FFT
 * autocorrelation r and a running sum of squares m. The pitch is the first "key maximum"
 * (highest point of a positive NSDF region) within [keyThreshold] of the highest one, refined
 * by parabolic interpolation, then checked by an octave guard. Only lags for [minHz]..[maxHz]
 * are considered. The period is finally refined from the NSDF peak at the largest multiple of
 * it below two thirds of the window, which divides the lag error by that multiple. All buffers are preallocated; [detect] is not thread-safe.
 */
class Mpm(
    val sampleRate: Int,
    val windowSize: Int,
    val minHz: Double = 27.0,
    val maxHz: Double = 1600.0,
    private val keyThreshold: Double = 0.9,
    private val options: TrackerOptions = TrackerOptions(),
) {
    private val minLag = max(2, floor(sampleRate / maxHz).toInt())
    private val maxLag = min(windowSize - 2, ceil(sampleRate / minHz).toInt())
    private val refineLag = windowSize * 2 / 3

    init {
        require(minLag < maxLag) { "Window too short for $minHz..$maxHz Hz" }
    }

    private val autocorrelation = Autocorrelation(windowSize)
    private val signal = DoubleArray(windowSize)
    private val acf = DoubleArray(windowSize)
    private val nsdf = DoubleArray(max(maxLag, refineLag) + 2)
    private val peaks = IntArray(maxLag / 2 + 1)
    private val noisePower = DoubleArray(autocorrelation.bins)
    private val power = DoubleArray(autocorrelation.bins)
    private val gateFft = if (options.harmonicGate > 0.0) Fft(autocorrelation.bins) else null
    private val gateIm = DoubleArray(if (gateFft != null) autocorrelation.bins else 0)
    private var noiseLearned = false

    /**
     * Learns [frame] as background (hum, rumble, room noise). Later [detect] calls subtract the
     * learned spectrum. The caller decides which frames are background, never a played note.
     */
    fun learnNoise(frame: FloatArray, alpha: Double = NOISE_ALPHA, alphaDown: Double = alpha) {
        removeMean(frame)
        autocorrelation.learn(signal, noisePower, if (noiseLearned) alpha else 1.0, if (noiseLearned) alphaDown else 1.0)
        noiseLearned = true
    }

    fun resetNoise() {
        noisePower.fill(0.0)
        noiseLearned = false
    }

    private fun removeMean(frame: FloatArray) {
        var mean = 0.0
        for (i in 0 until windowSize) mean += frame[i]
        mean /= windowSize
        for (i in 0 until windowSize) signal[i] = frame[i] - mean
    }

    /**
     * Estimates the pitch of the first [windowSize] samples of [frame], or null if none is found.
     * With [targetsHz] and [TrackerOptions.preferTargets], a key maximum near a target wins over
     * a stronger one elsewhere.
     */
    fun detect(frame: FloatArray, targetsHz: DoubleArray? = null): PitchEstimate? {
        removeMean(frame)
        var energy = 0.0
        for (i in 0 until windowSize) energy += signal[i] * signal[i]
        if (energy <= 0.0) return null
        val energyLeft = autocorrelation.compute(
            signal, acf, if (noiseLearned) noisePower else null,
            options.oversubtract, options.compression,
        ).coerceIn(0.0, 1.0)
        if (acf[0] <= 0.0 || energyLeft < MIN_ENERGY_LEFT) return null
        // m(τ) is a sum of squares of the raw frame; after noise subtraction it is scaled by the
        // share of energy that is left, which assumes the noise is spread evenly over the frame.
        // A compressed spectrum gives r(τ) in other units: rescale so r(0) is the energy left.
        if (options.compression != 1.0) {
            val k = energy * energyLeft / acf[0]
            for (tau in 0 until windowSize) acf[tau] *= k
        }
        var m = 2.0 * energy
        for (tau in 0 until nsdf.size) {
            if (tau > 0) {
                val a = signal[tau - 1]
                val b = signal[windowSize - tau]
                m -= a * a + b * b
            }
            nsdf[tau] = if (m > 0.0) 2.0 * acf[tau] / (m * energyLeft) else 0.0
        }

        val count = findKeyMaxima()
        if (count == 0) return null
        var highest = 0.0
        for (i in 0 until count) highest = max(highest, nsdf[peaks[i]])
        var chosen = 0
        while (nsdf[peaks[chosen]] < keyThreshold * highest) chosen++

        var lag = refinedLag(peaks[chosen])
        var clarity = refinedValue(peaks[chosen])
        // Octave guard: a strong even harmonic can put a key maximum at half the period. Move to
        // the maximum near double the lag when it is clearly more periodic (residual halved).
        while (true) {
            val target = 2.0 * lag
            var better = -1
            for (i in chosen + 1 until count) {
                val candidate = refinedLag(peaks[i])
                if (abs(candidate - target) > OCTAVE_TOLERANCE * target) continue
                val value = refinedValue(peaks[i])
                if (value - clarity > OCTAVE_MIN_GAIN && 1.0 - value < 0.5 * (1.0 - clarity)) better = i
                break
            }
            if (better < 0) break
            chosen = better
            lag = refinedLag(peaks[chosen])
            clarity = refinedValue(peaks[chosen])
        }
        if (options.preferTargets && targetsHz != null && targetsHz.isNotEmpty() && !nearTarget(sampleRate / lag, targetsHz)) {
            var best = -1
            for (i in 0 until count) {
                if (!nearTarget(sampleRate / refinedLag(peaks[i]), targetsHz)) continue
                if (best < 0 || nsdf[peaks[i]] > nsdf[peaks[best]]) best = i
            }
            if (best >= 0 && refinedValue(peaks[best]) >= PRIOR_MIN_SHARE * clarity) {
                chosen = best
                lag = refinedLag(peaks[chosen])
                clarity = refinedValue(peaks[chosen])
            }
        }
        val hz = sampleRate / refine(lag)
        if (options.priorHard && options.preferTargets && targetsHz != null && targetsHz.isNotEmpty() && !nearTarget(hz, targetsHz)) return PitchEstimate(hz, 0.0)
        if (gateFft != null) {
            hannSpectrum(gateFft)
            if (harmonicShare(hz) < options.harmonicGate) return PitchEstimate(hz, 0.0)
        }
        return PitchEstimate(hz, min(clarity, 1.0))
    }

    /** Power spectrum of the Hann-windowed, zero-padded frame into [power]. */
    private fun hannSpectrum(fft: Fft) {
        power.fill(0.0)
        gateIm.fill(0.0)
        for (i in 0 until windowSize) power[i] = signal[i] * (0.5 - 0.5 * kotlin.math.cos(2.0 * kotlin.math.PI * i / windowSize))
        fft.transform(power, gateIm)
        for (i in power.indices) power[i] = power[i] * power[i] + gateIm[i] * gateIm[i]
    }

    private fun nearTarget(hz: Double, targetsHz: DoubleArray): Boolean =
        targetsHz.any { abs(1200.0 * kotlin.math.log2(hz / it)) <= PRIOR_CENTS }

    /**
     * Share of spectral magnitude between f0/2 and [HARMONIC_TOP_HZ] that lies on the harmonics
     * of [f0] (each searched within ±1 % plus two bins for string inharmonicity).
     */
    fun harmonicShare(f0: Double): Double {
        val bins = autocorrelation.bins
        val binHz = sampleRate.toDouble() / bins
        val top = min(HARMONIC_TOP_HZ, sampleRate / 2.0 - binHz)
        val lo = max(1, (0.5 * f0 / binHz).toInt())
        val hi = min(bins / 2 - 1, (top / binHz).toInt())
        if (hi <= lo) return 0.0
        var total = 0.0
        for (i in lo..hi) total += kotlin.math.sqrt(power[i])
        if (total <= 0.0) return 0.0
        var harmonic = 0.0
        var lastEnd = -1
        var k = 1
        while (k * f0 <= top) {
            val center = k * f0 / binHz
            val reach = 2 + (0.01 * center).toInt()
            var peak = center.roundToInt()
            for (i in max(lo, center.roundToInt() - reach)..min(hi, center.roundToInt() + reach)) if (power[i] > power[peak.coerceIn(lo, hi)]) peak = i
            for (i in max(max(lo, peak - 2), lastEnd + 1)..min(hi, peak + 2)) harmonic += kotlin.math.sqrt(power[i])
            lastEnd = max(lastEnd, min(hi, peak + 2))
            k++
        }
        return harmonic / total
    }

    /** Re-estimates [lag] from the NSDF peak nearest its largest multiple up to [refineLag]. */
    private fun refine(lag: Double): Double {
        val multiple = (refineLag / lag).toInt()
        if (multiple < 2) return lag
        var tau = (multiple * lag).roundToInt()
        while (tau + 2 < nsdf.size && nsdf[tau + 1] > nsdf[tau]) tau++
        while (tau > 1 && nsdf[tau - 1] > nsdf[tau]) tau--
        if (nsdf[tau] <= 0.0 || tau + 1 >= nsdf.size) return lag
        val refined = refinedLag(tau) / multiple
        return if (abs(refined - lag) < REFINE_TOLERANCE * lag) refined else lag
    }

    /** Fills [peaks] with the lag of the highest point of each positive NSDF region; returns the count. */
    private fun findKeyMaxima(): Int {
        var tau = 1
        // Skip the lobe around τ = 0, which is always positive.
        while (tau <= maxLag && nsdf[tau] > 0.0) tau++
        var count = 0
        var best = -1
        while (tau <= maxLag) {
            if (nsdf[tau] > 0.0) {
                if (tau >= minLag && (best < 0 || nsdf[tau] > nsdf[best])) best = tau
            } else if (best >= 0) {
                count = addPeak(best, count)
                best = -1
            }
            tau++
        }
        if (best >= 0) count = addPeak(best, count)
        return count
    }

    private fun addPeak(tau: Int, count: Int): Int {
        // Keep true local maxima only, not a region clipped by the lag range.
        if (tau == minLag || tau == maxLag || nsdf[tau] < nsdf[tau - 1] || nsdf[tau] < nsdf[tau + 1]) return count
        peaks[count] = tau
        return count + 1
    }

    private fun refinedLag(tau: Int): Double {
        val a = nsdf[tau - 1]
        val b = nsdf[tau]
        val c = nsdf[tau + 1]
        val denominator = a - 2.0 * b + c
        return if (denominator == 0.0) tau.toDouble() else tau + 0.5 * (a - c) / denominator
    }

    private fun refinedValue(tau: Int): Double {
        val a = nsdf[tau - 1]
        val b = nsdf[tau]
        val c = nsdf[tau + 1]
        val denominator = a - 2.0 * b + c
        return if (denominator == 0.0) b else b - (a - c) * (a - c) / (8.0 * denominator)
    }

    private companion object {
        const val OCTAVE_TOLERANCE = 0.03
        const val OCTAVE_MIN_GAIN = 0.02
        const val REFINE_TOLERANCE = 0.01

        /** Weight of each new background frame: about a quarter second of memory at 45 hops/s. */
        const val NOISE_ALPHA = 0.08

        /** A frame that is almost all learned background has no pitch of its own. */
        const val MIN_ENERGY_LEFT = 0.05

        /** A key maximum within this distance of a target string counts as that string. */
        const val PRIOR_CENTS = 150.0
        /** A near-target key maximum must reach this share of the default choice's clarity. */
        const val PRIOR_MIN_SHARE = 0.5
        const val HARMONIC_TOP_HZ = 4000.0
    }
}
