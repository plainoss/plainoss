package app.plainoss.tuner.dsp

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * One analysis result. [hz] is null when there is no confident pitch (silence, noise, the
 * attack of a pluck). [levelDb] is the input RMS level in dBFS, used for the "listening" dot.
 */
data class PitchReading(val hz: Double?, val clarity: Float, val levelDb: Float)

/**
 * Streams microphone samples into pitch readings: windowing with hop, McLeod pitch detection,
 * noise gate, onset skip, outlier-rejecting smoothing, note hysteresis and a short hold.
 *
 * - [windowSize] 4096 for guitar/ukulele, 8192 for bass; [hopSize] is windowSize / 4.
 * - [process] consumes any number of samples and returns the reading for the most recent
 *   completed hop, or null if this chunk completed no hop.
 * - [reset] clears all history (call when the tuning or instrument changes).
 *
 * Per hop: the hop's RMS gives [PitchReading.levelDb]; below [GATE_DB] or under [MIN_CLARITY]
 * there is no new pitch. An energy jump of [ONSET_RATIO] marks a pluck, whose attack is skipped
 * for [ONSET_SKIP_HOPS] hops. Raw pitches are smoothed in cents (median of the last
 * [MEDIAN_SIZE], then an EMA). A pitch more than [JUMP_CENTS] away from the current note is
 * ignored unless [JUMP_CONFIRM_HOPS] consecutive hops agree, which starts a new note. Without a
 * new pitch the last one is held for [HOLD_SECONDS].
 */
class PitchTracker(
    val sampleRate: Int,
    val windowSize: Int = 4096,
    val minHz: Double = 27.0,
    val maxHz: Double = 1600.0,
) {
    val hopSize: Int = windowSize / 4

    private val mpm = Mpm(sampleRate, windowSize, minHz, maxHz)
    private val ring = FloatArray(windowSize)
    private val frame = FloatArray(windowSize)
    private var writePos = 0
    private var hopFill = 0
    private var hopEnergy = 0.0
    private var previousMeanSquare = 0.0
    private var skipHops = 0

    private val holdHops = (HOLD_SECONDS * sampleRate / hopSize).roundToInt()
    private var hopsWithoutPitch = 0

    private val recent = DoubleArray(MEDIAN_SIZE)
    private val sorted = DoubleArray(MEDIAN_SIZE)
    private var recentCount = 0
    private var recentPos = 0
    private val pending = DoubleArray(JUMP_CONFIRM_HOPS)
    private var pendingCount = 0
    /** Smoothed pitch in cents relative to A4 = 440 Hz; NaN when no note is held. */
    private var smoothedCents = Double.NaN

    fun process(samples: FloatArray, count: Int = samples.size): PitchReading? {
        var reading: PitchReading? = null
        for (i in 0 until count) {
            val s = samples[i]
            ring[writePos] = s
            writePos = if (writePos + 1 == windowSize) 0 else writePos + 1
            hopEnergy += s * s
            if (++hopFill == hopSize) {
                reading = analyzeHop()
                hopFill = 0
                hopEnergy = 0.0
            }
        }
        return reading
    }

    fun reset() {
        ring.fill(0f)
        writePos = 0
        hopFill = 0
        hopEnergy = 0.0
        previousMeanSquare = 0.0
        skipHops = 0
        hopsWithoutPitch = 0
        clearNote()
    }

    private fun analyzeHop(): PitchReading {
        val meanSquare = hopEnergy / hopSize
        val levelDb = 10.0 * log10(max(meanSquare, MIN_MEAN_SQUARE))
        val gated = levelDb < GATE_DB
        if (!gated && meanSquare > ONSET_RATIO * previousMeanSquare) skipHops = ONSET_SKIP_HOPS
        previousMeanSquare = meanSquare

        var clarity = 0.0
        when {
            gated -> withoutPitch()
            skipHops > 0 -> skipHops--
            else -> {
                ring.copyInto(frame, 0, writePos, windowSize)
                ring.copyInto(frame, windowSize - writePos, 0, writePos)
                val estimate = mpm.detect(frame)
                clarity = estimate?.clarity ?: 0.0
                if (estimate != null && estimate.clarity >= MIN_CLARITY) {
                    hopsWithoutPitch = 0
                    accept(1200.0 * log2(estimate.hz / A4_HZ))
                } else {
                    withoutPitch()
                }
            }
        }
        val hz = if (smoothedCents.isNaN()) null else A4_HZ * 2.0.pow(smoothedCents / 1200.0)
        return PitchReading(hz, clarity.toFloat(), levelDb.toFloat())
    }

    private fun withoutPitch() {
        if (++hopsWithoutPitch > holdHops) clearNote()
    }

    private fun accept(cents: Double) {
        if (smoothedCents.isNaN()) {
            pending[0] = cents
            pendingCount = 1
            startNote()
            return
        }
        if (abs(cents - smoothedCents) <= JUMP_CENTS) {
            pendingCount = 0
            push(cents)
            smoothedCents += EMA_ALPHA * (median() - smoothedCents)
            return
        }
        if (pendingCount > 0 && abs(cents - pending[pendingCount - 1]) > JUMP_CENTS) pendingCount = 0
        pending[pendingCount++] = cents
        if (pendingCount == JUMP_CONFIRM_HOPS) startNote()
    }

    /** Replaces the current note with the pending candidate pitches. */
    private fun startNote() {
        recentCount = 0
        recentPos = 0
        for (i in 0 until pendingCount) push(pending[i])
        pendingCount = 0
        smoothedCents = median()
    }

    private fun clearNote() {
        recentCount = 0
        recentPos = 0
        pendingCount = 0
        smoothedCents = Double.NaN
    }

    private fun push(cents: Double) {
        recent[recentPos] = cents
        recentPos = (recentPos + 1) % MEDIAN_SIZE
        if (recentCount < MEDIAN_SIZE) recentCount++
    }

    private fun median(): Double {
        recent.copyInto(sorted, endIndex = recentCount)
        sorted.sort(0, recentCount)
        val mid = recentCount / 2
        return if (recentCount % 2 == 1) sorted[mid] else 0.5 * (sorted[mid - 1] + sorted[mid])
    }

    companion object {
        /** Hops quieter than this (dBFS RMS) carry no pitch. */
        const val GATE_DB = -55.0
        /** Minimum MPM clarity for a pitch to count. */
        const val MIN_CLARITY = 0.85
        /** Hop energy ratio over the previous hop that marks an onset. */
        const val ONSET_RATIO = 2.5
        /** Hops skipped after an onset (the attack is noisy and inharmonic). */
        const val ONSET_SKIP_HOPS = 2
        const val MEDIAN_SIZE = 5
        const val EMA_ALPHA = 0.3
        /** Distance from the current note beyond which a pitch is a candidate new note. */
        const val JUMP_CENTS = 60.0
        /** Consecutive agreeing hops needed to switch notes; fewer are rejected as outliers. */
        const val JUMP_CONFIRM_HOPS = 2
        /** How long the last pitch is held after the signal drops out. */
        const val HOLD_SECONDS = 1.0

        private const val A4_HZ = 440.0
        private const val MIN_MEAN_SQUARE = 1e-12
    }
}
