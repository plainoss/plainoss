package app.plainoss.tuner.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** A pitch found from the harmonics of an expected string, with its [salience] score. */
data class StringPitch(val hz: Double, val salience: Double)

/**
 * Looks for the harmonics of the strings being tuned in one frame (subharmonic summation, as in
 * Hermes 1988 and PEFAC, Gonzalez & Brookes 2014, restricted to the strings' neighbourhoods).
 *
 * The frame is Hann-windowed and transformed with 4× zero padding. Magnitudes are compressed
 * (|X|^0.5) and whitened (divided by a local floor: the average over ±[WHITEN_HZ] with peaks clipped), so a partial
 * scores by how far it stands out of the sound around it, not by its loudness: steady and
 * broadband noise sit near 1 everywhere. Each candidate f0 within ±[SEARCH_CENTS] of a string,
 * in [STEP_CENTS] steps, scores the sum over partials k = 1…[PARTIALS] of ln(peak) (peaks below
 * 1 count 0) weighted by k^-[PARTIAL_DECAY], where the peak is the largest whitened magnitude
 * within the partial's tolerance: wider above k·f0 than below, as string stiffness raises upper
 * partials (f_k = k·f0·√(1 + B·k²)). Candidates whose odd partials are much weaker than their
 * even ones are an octave below the true note and are rejected.
 *
 * The frequency of the best candidate is then measured from its strongest low partials, each
 * refined by parabolic interpolation of the log magnitude: f0 = mean of f_k / k weighted by peak
 * strength over k ≤ [MEASURE_PARTIALS]. With [robust] (used when a learned listener has named
 * the note, [TrackerOptions.stringLead]) each partial up to [ROBUST_PARTIALS] votes instead and
 * the votes near the weighted median are averaged, so one partial of another sound moves one
 * vote, not the result.
 */
class StringHarmonics(val sampleRate: Int, val windowSize: Int, private val robust: Boolean = false) {
    private val partialHz = DoubleArray(ROBUST_PARTIALS)
    private val partialWeight = DoubleArray(ROBUST_PARTIALS)
    private val fft = Fft(nextPowerOfTwo(4 * windowSize))
    private val half = fft.size / 2
    private val binHz = sampleRate.toDouble() / fft.size
    private val re = DoubleArray(fft.size)
    private val im = DoubleArray(fft.size)
    private val magnitude = DoubleArray(half)
    private val white = DoubleArray(half)
    private val prefix = DoubleArray(half + 1)
    private val floor = DoubleArray(half)
    private val hann = DoubleArray(windowSize) { 0.5 - 0.5 * cos(2.0 * PI * it / windowSize) }
    private val whitenBins = max(1, (WHITEN_HZ / binHz).toInt())

    /**
     * The best-scoring pitch near any of [targetsHz] in [signal] (mean removed, [windowSize]
     * samples), or null when none has a salience of at least [minSalience].
     */
    fun find(signal: DoubleArray, targetsHz: DoubleArray, minSalience: Double, searchCents: Double = SEARCH_CENTS): StringPitch? {
        spectrum(signal)
        var bestHz = 0.0
        var bestScore = 0.0
        for (target in targetsHz) {
            var cents = -searchCents
            while (cents <= searchCents) {
                val f0 = target * 2.0.pow(cents / 1200.0)
                val score = score(f0)
                if (score > bestScore) {
                    bestScore = score
                    bestHz = f0
                }
                cents += STEP_CENTS
            }
        }
        if (bestScore < minSalience || !oddPartialsPresent(bestHz)) return null
        return StringPitch(measure(bestHz), bestScore)
    }

    private fun spectrum(signal: DoubleArray) {
        for (i in 0 until windowSize) re[i] = signal[i] * hann[i]
        re.fill(0.0, windowSize)
        im.fill(0.0)
        fft.transform(re, im)
        for (i in 0 until half) magnitude[i] = sqrt(sqrt(re[i] * re[i] + im[i] * im[i]))
        // The floor under the partials: a local mean, recomputed twice with bins above
        // [CLIP] times the previous mean clipped, so the partials themselves barely raise it.
        magnitude.copyInto(white, endIndex = half)
        repeat(FLOOR_PASSES) { pass ->
            prefix[0] = 0.0
            for (i in 0 until half) prefix[i + 1] = prefix[i] + white[i]
            for (i in 0 until half) {
                val lo = max(0, i - whitenBins)
                val hi = min(half, i + whitenBins + 1)
                floor[i] = (prefix[hi] - prefix[lo]) / (hi - lo)
            }
            if (pass < FLOOR_PASSES - 1) for (i in 0 until half) white[i] = min(magnitude[i], CLIP * floor[i])
        }
        for (i in 0 until half) white[i] = if (floor[i] > 0.0) magnitude[i] / floor[i] else 0.0
    }

    private fun score(f0: Double): Double {
        var s = 0.0
        for (k in 1..PARTIALS) s += partialScore(f0, k) * WEIGHTS[k]
        return s
    }

    private fun partialScore(f0: Double, k: Int): Double {
        val peak = white[peakBin(f0, k)]
        return if (peak > 1.0) ln(peak) else 0.0
    }

    /** Bin of the largest whitened magnitude in partial [k]'s tolerance, or 0 out of range. */
    private fun peakBin(f0: Double, k: Int): Int {
        val f = k * f0
        val lo = ((f * (1.0 - LOW_TOLERANCE)) / binHz - 2).toInt()
        val hi = ((f * (1.0 + HIGH_TOLERANCE * k * k / (PARTIALS * PARTIALS) + LOW_TOLERANCE)) / binHz + 2).toInt()
        if (lo < 1 || hi >= half - 1 || f > MAX_PARTIAL_HZ) return 0
        var best = lo
        for (i in lo + 1..hi) if (white[i] > white[best]) best = i
        return best
    }

    private fun oddPartialsPresent(f0: Double): Boolean {
        var odd = 0.0
        var even = 0.0
        for (k in 1..PARTIALS) {
            val s = partialScore(f0, k)
            if (k % 2 == 1) odd += s else even += s
        }
        return odd >= MIN_ODD_SHARE * even
    }

    /**
     * The robust measure: each partial up to [ROBUST_PARTIALS] votes f_k / k; the weighted median
     * names the pitch and the votes within [ROBUST_CENTS] of it are averaged. A partial of
     * another sound that falls into one tolerance window moves one vote, not the result.
     */
    private fun measureRobust(f0: Double): Double {
        var n = 0
        var total = 0.0
        for (k in 1..ROBUST_PARTIALS) {
            var bin = peakBin(f0, k)
            if (bin == 0 || white[bin] < MEASURE_MIN_PEAK) continue
            while (bin + 2 < half && magnitude[bin + 1] > magnitude[bin]) bin++
            while (bin > 1 && magnitude[bin - 1] > magnitude[bin]) bin--
            val a = ln(max(magnitude[bin - 1], TINY))
            val b = ln(max(magnitude[bin], TINY))
            val c = ln(max(magnitude[bin + 1], TINY))
            val d = a - 2.0 * b + c
            val offset = if (d < 0.0) (0.5 * (a - c) / d).coerceIn(-0.5, 0.5) else 0.0
            partialHz[n] = (bin + offset) * binHz / k
            partialWeight[n] = ln(white[bin])
            total += partialWeight[n]
            n++
        }
        if (n == 0) return f0
        // Weighted median by selection: n is at most ROBUST_PARTIALS.
        var median = partialHz[0]
        var bestGap = Double.MAX_VALUE
        for (i in 0 until n) {
            var below = 0.0
            for (j in 0 until n) if (partialHz[j] < partialHz[i]) below += partialWeight[j]
            val gap = kotlin.math.abs(below + 0.5 * partialWeight[i] - 0.5 * total)
            if (gap < bestGap) { bestGap = gap; median = partialHz[i] }
        }
        val span = median * (2.0.pow(ROBUST_CENTS / 1200.0) - 1.0)
        var sum = 0.0
        var weight = 0.0
        for (i in 0 until n) if (kotlin.math.abs(partialHz[i] - median) <= span) { sum += partialWeight[i] * partialHz[i]; weight += partialWeight[i] }
        return if (weight > 0.0) sum / weight else median
    }

    private fun measure(f0: Double): Double {
        if (robust) return measureRobust(f0)
        var sum = 0.0
        var weight = 0.0
        for (k in 1..MEASURE_PARTIALS) {
            var bin = peakBin(f0, k)
            if (bin == 0 || white[bin] < MEASURE_MIN_PEAK) continue
            // The tolerance can end on the flank of the peak: climb to its top.
            while (bin + 2 < half && magnitude[bin + 1] > magnitude[bin]) bin++
            while (bin > 1 && magnitude[bin - 1] > magnitude[bin]) bin--
            val a = ln(max(magnitude[bin - 1], TINY))
            val b = ln(max(magnitude[bin], TINY))
            val c = ln(max(magnitude[bin + 1], TINY))
            val d = a - 2.0 * b + c
            val offset = if (d < 0.0) (0.5 * (a - c) / d).coerceIn(-0.5, 0.5) else 0.0
            val w = ln(white[bin])
            sum += w * (bin + offset) * binHz / k
            weight += w
        }
        return if (weight > 0.0) sum / weight else f0
    }

    companion object {
        const val SEARCH_CENTS = 150.0
        const val STEP_CENTS = 3.0
        const val PARTIALS = 8
        const val MEASURE_PARTIALS = 4
        const val PARTIAL_DECAY = 0.5
        const val WHITEN_HZ = 200.0
        const val FLOOR_PASSES = 3
        const val CLIP = 1.5
        const val MAX_PARTIAL_HZ = 5000.0
        /** Below k·f0: window spread only. Above: up to this much more at the 8th partial (stiffness). */
        const val LOW_TOLERANCE = 0.004
        const val HIGH_TOLERANCE = 0.02
        const val MIN_ODD_SHARE = 0.35
        const val MEASURE_MIN_PEAK = 2.0
        const val ROBUST_PARTIALS = 6
        const val ROBUST_CENTS = 12.0
        private const val TINY = 1e-30
        private val WEIGHTS = DoubleArray(PARTIALS + 1) { if (it == 0) 0.0 else it.toDouble().pow(-PARTIAL_DECAY) }

        private fun nextPowerOfTwo(n: Int): Int {
            var p = 1
            while (p < n) p = p shl 1
            return p
        }
    }
}
