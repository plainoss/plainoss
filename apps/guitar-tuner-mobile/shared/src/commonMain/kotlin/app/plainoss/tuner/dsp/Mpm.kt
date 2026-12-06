package app.plainoss.tuner.dsp

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A single-frame pitch estimate. [clarity] is the NSDF peak height, 1 for a perfectly periodic
 * frame. [fromHarmonics]: found by [StringHarmonics] where the period was unclear.
 */
data class PitchEstimate(val hz: Double, val clarity: Double, val fromHarmonics: Boolean = false)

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
    private var noiseLearned = false
    private val harmonics = if (options.harmonicRescue || options.stringLead) StringHarmonics(sampleRate, windowSize, robust = options.stringLead) else null

    /**
     * Learns [frame] as background (hum, rumble, room noise). Later [detect] calls subtract the
     * learned spectrum. The caller decides which frames are background, never a played note.
     */
    fun learnNoise(frame: FloatArray, alpha: Double = NOISE_ALPHA) {
        removeMean(frame)
        autocorrelation.learn(signal, noisePower, if (noiseLearned) alpha else 1.0)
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
        val estimate = detectPeriod(frame, targetsHz)
        val harmonics = harmonics ?: return estimate
        if (!options.harmonicRescue) return estimate
        if (targetsHz == null || targetsHz.isEmpty()) return estimate
        // Only where the period is unclear: a clear pitch off every string is a fretted note or
        // another sound, which the string prior and the off-target confirmation deal with.
        if (estimate != null && estimate.clarity >= PRIOR_MIN_CLARITY) return estimate
        val found = harmonics.find(signal, targetsHz, options.harmonicMinSalience) ?: return estimate
        return PitchEstimate(found.hz, RESCUE_CLARITY, fromHarmonics = true)
    }

    private fun detectPeriod(frame: FloatArray, targetsHz: DoubleArray?): PitchEstimate? {
        removeMean(frame)
        var energy = 0.0
        for (i in 0 until windowSize) energy += signal[i] * signal[i]
        if (energy <= 0.0) return null
        val energyLeft = autocorrelation.compute(signal, acf, if (noiseLearned) noisePower else null, options.oversubtract).coerceIn(0.0, 1.0)
        if (acf[0] <= 0.0 || energyLeft < options.minEnergyLeft) return null
        // m(τ) is a sum of squares of the raw frame; after noise subtraction it is scaled by the
        // share of energy that is left, which assumes the noise is spread evenly over the frame.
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
                val f = sampleRate / refinedLag(peaks[i])
                if (!nearTarget(f, targetsHz)) continue
                // A candidate related to the sound that won by a whole-number ratio is that sound:
                // an overtone (hum's 150 Hz next to D3) or an undertone, whose key maximum every
                // periodic sound has at 2T, 3T… (a clean 170 Hz must not read as E2 at 85 Hz).
                if (harmonicallyRelated(f, sampleRate / lag)) continue
                if (best < 0 || nsdf[peaks[i]] > nsdf[peaks[best]]) best = i
            }
            // The swap must itself be a clear pitch, or a clear frame would turn unclear.
            if (best >= 0 && refinedValue(peaks[best]) >= max(PRIOR_MIN_CLARITY, PRIOR_MIN_SHARE * clarity)) {
                chosen = best
                lag = refinedLag(peaks[chosen])
                clarity = refinedValue(peaks[chosen])
            }
        }
        return PitchEstimate(sampleRate / refine(lag), min(clarity, 1.0))
    }

    private val oneTarget = DoubleArray(1)

    /** The pitch [StringHarmonics] finds near [hz] in the frame last given to [detect], or null. */
    fun harmonicsNear(hz: Double, minSalience: Double, cents: Double): PitchEstimate? {
        val h = harmonics ?: return null
        oneTarget[0] = hz
        val found = h.find(signal, oneTarget, minSalience, cents) ?: return null
        return PitchEstimate(found.hz, RESCUE_CLARITY, fromHarmonics = true)
    }

    private fun harmonicallyRelated(a: Double, b: Double): Boolean {
        val ratio = if (a > b) a / b else b / a
        val k = ratio.roundToInt()
        return k >= 2 && abs(ratio / k - 1.0) < HARMONIC_TOLERANCE
    }

    private fun nearTarget(hz: Double, targetsHz: DoubleArray): Boolean =
        targetsHz.any { abs(1200.0 * kotlin.math.log2(hz / it)) <= PRIOR_CENTS }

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

        /** A key maximum within this distance of a target string counts as that string. */
        const val PRIOR_CENTS = 150.0
        /** A near-target key maximum must reach this share of the default choice's clarity. */
        const val PRIOR_MIN_SHARE = 0.5
        /** Matches [PitchTracker.MIN_CLARITY]: a swap never produces an unclear pitch. */
        const val PRIOR_MIN_CLARITY = 0.85
        const val HARMONIC_TOLERANCE = 0.015
        /** Clarity reported for a pitch found from a string's harmonics: clear enough to show. */
        const val RESCUE_CLARITY = 0.9
    }
}
