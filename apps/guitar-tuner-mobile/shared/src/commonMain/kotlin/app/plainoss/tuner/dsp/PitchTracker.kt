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
data class PitchReading(val hz: Double?, val clarity: Float, val levelDb: Float, val noisy: Boolean = false)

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
 * new pitch the last one is held for [HOLD_SECONDS]. With [TrackerOptions.stringLead] a learned
 * listener ([StringNet]) says whether a plucked string is sounding and near which pitch, and
 * only the exact frequency is measured here, around that pitch.
 */
class PitchTracker(
    val sampleRate: Int,
    val windowSize: Int = 4096,
    val minHz: Double = 27.0,
    val maxHz: Double = 1600.0,
    val options: TrackerOptions = TrackerOptions(),
) {
    val hopSize: Int = windowSize / 4

    /** Frequencies of the strings being tuned, used by [TrackerOptions.preferTargets]; null when unknown (chromatic). */
    var targetsHz: DoubleArray? = null

    private val mpm = Mpm(sampleRate, windowSize, minHz, maxHz, options = options)
    /** The learned listener of [TrackerOptions.stringLead], fed every sample. */
    private val net = if (options.stringLead) StringNet(sampleRate) else null
    /** Test seam: stands in for the listener of [TrackerOptions.stringLead]; given the samples seen, returns the MIDI note sounding or null. */
    internal var guide: ((Long) -> Int?)? = null
    private var samplesSeen = 0L
    private var sureHops = 0
    private var doubtHops = 0
    private var agreeHops = 0
    private val ring = FloatArray(windowSize)
    private val frame = FloatArray(windowSize)
    private var writePos = 0
    private var hopFill = 0
    private var hopEnergy = 0.0
    private var previousMeanSquare = 0.0
    private var skipHops = 0
    /** Hops since the last pluck; steady background (hum) has none. Starts "long ago". */
    private var hopsSinceOnset = Int.MAX_VALUE / 2
    /** A pluck happened after the current note began, so a jump to a new note is plausible. */
    private var pluckedSinceNote = false
    /** Consecutive loud hops without a clear pitch: the room drowns the string. */
    private var unclearHops = 0

    private val holdHops = (HOLD_SECONDS * sampleRate / hopSize).roundToInt()
    private var hopsWithoutPitch = 0

    private val recent = DoubleArray(MEDIAN_SIZE)
    private val sorted = DoubleArray(MEDIAN_SIZE)
    private var recentCount = 0
    private var recentPos = 0
    private val pending = DoubleArray(maxOf(JUMP_CONFIRM_HOPS, options.startConfirmHops, options.offTargetConfirmHops, options.harmonicStartHops))
    private var pendingCount = 0
    /** Smoothed pitch in cents relative to A4 = 440 Hz; NaN when no note is held. */
    private var smoothedCents = Double.NaN

    fun process(samples: FloatArray, count: Int = samples.size): PitchReading? {
        var reading: PitchReading? = null
        for (i in 0 until count) {
            val s = samples[i]
            ring[writePos] = s
            writePos = if (writePos + 1 == windowSize) 0 else writePos + 1
            net?.add(s)
            samplesSeen++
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
        hopsSinceOnset = Int.MAX_VALUE / 2
        unclearHops = 0
        mpm.resetNoise()
        net?.reset()
        sureHops = 0
        doubtHops = 0
        agreeHops = 0
        roomMeanSquare = 0.0
        roomRun = 0
        hopsWithoutPitch = 0
        clearNote()
    }

    private fun analyzeHop(): PitchReading {
        val meanSquare = hopEnergy / hopSize
        val levelDb = 10.0 * log10(max(meanSquare, MIN_MEAN_SQUARE))
        val gated = levelDb < GATE_DB
        // The first hop after silence-from-start is not a pluck; previous energy must exist.
        if (!gated && previousMeanSquare > MIN_MEAN_SQUARE && meanSquare > ONSET_RATIO * previousMeanSquare) {
            skipHops = ONSET_SKIP_HOPS
            hopsSinceOnset = 0
            pluckedSinceNote = true
        } else {
            hopsSinceOnset++
        }
        previousMeanSquare = meanSquare

        var clarity = 0.0
        var unclear = false
        var skipped = false
        when {
            gated -> {
                roomRun = 0
                withoutPitch()
            }
            skipHops > 0 -> {
                roomRun = 0
                skipHops--
                skipped = true
            }
            else -> {
                ring.copyInto(frame, 0, writePos, windowSize)
                ring.copyInto(frame, windowSize - writePos, 0, writePos)
                var estimate = mpm.detect(frame, targetsHz)
                if (options.stringLead) estimate = led(estimate)
                clarity = estimate?.clarity ?: 0.0
                val periodic = estimate != null && estimate.clarity >= MIN_CLARITY
                // A steady pitch at a mains frequency with no pluck for a second is hum, not a string.
                val hum = periodic && hopsSinceOnset > steadyHops && isMains(estimate.hz)
                if (periodic && !hum) {
                    roomRun = 0
                    hopsWithoutPitch = 0
                    accept(1200.0 * log2(estimate.hz / A4_HZ), estimate.fromHarmonics)
                } else if (hum) {
                    // Steady hum is learned and subtracted from later frames. Only hum: noise
                    // that comes and goes (voices, drums) would be subtracted where it is absent
                    // and bend the string's spectrum.
                    if (!smoothedCents.isNaN() && isMains(A4_HZ * 2.0.pow(smoothedCents / 1200.0))) clearNote()
                    roomRun = 0
                    mpm.learnNoise(frame)
                    withoutPitch()
                } else {
                    unclear = true
                    // No note and no pluck for a while: what the microphone hears is the room.
                    if (options.learnRoom) trackRoomLevel(levelDb)
                    if (options.learnRoom && smoothedCents.isNaN() && hopsSinceOnset > roomHops && quietAsRoom(meanSquare) && steadyRoom()) {
                        mpm.learnNoise(frame)
                        roomMeanSquare = if (roomMeanSquare == 0.0) meanSquare else roomMeanSquare + ROOM_LEVEL_ALPHA * (meanSquare - roomMeanSquare)
                    }
                    withoutPitch()
                }
            }
        }
        // Bursts in the noise look like plucks and skip a hop; they do not make the room clear.
        if (!skipped) unclearHops = if (unclear && levelDb > NOISY_DB && smoothedCents.isNaN()) unclearHops + 1 else 0
        val hz = if (smoothedCents.isNaN()) null else A4_HZ * 2.0.pow(smoothedCents / 1200.0)
        return PitchReading(hz, clarity.toFloat(), levelDb.toFloat(), noisy = unclearHops > steadyHops)
    }

    /**
     * [TrackerOptions.stringLead]: what the listener makes of this hop. Returns [estimate] when
     * it is a clear period at the note the listener hears (or the note shown), else the pitch
     * measured from the string's partials around that note, or null when the listener hears no
     * string or nothing can be measured there.
     */
    private fun led(estimate: PitchEstimate?): PitchEstimate? {
        val guided = guide
        val heard = guided?.invoke(samplesSeen)
        val p = if (guided != null) (if (heard != null) 1f else 0f) else net!!.stringProbability
        val heardMidi = heard?.toDouble() ?: net!!.midi
        val heardHz = A4_HZ * 2.0.pow((heardMidi - 69.0) / 12.0)
        val held = !smoothedCents.isNaN()
        val heldHz = if (held) A4_HZ * 2.0.pow(smoothedCents / 1200.0) else 0.0
        val string = p >= options.leadKeep
        sureHops = if (p >= options.leadStart) sureHops + 1 else 0
        doubtHops = if (string) 0 else doubtHops + 1
        // A clear period at the pitch the listener hears needs less of its confidence.
        val agrees = p >= options.leadAgree && estimate != null && estimate.clarity >= MIN_CLARITY && abs(1200.0 * log2(estimate.hz / heardHz)) <= LEAD_CENTS
        agreeHops = if (agrees) agreeHops + 1 else 0
        val starts = sureHops >= LEAD_START_HOPS || agreeHops >= LEAD_START_HOPS
        // The listener hears another note than the one shown: a new pluck.
        val other = held && abs(1200.0 * log2(heardHz / heldHz)) > LEAD_CENTS
        if (held && doubtHops >= LEAD_RELEASE_HOPS) clearNote()
        val hz: Double
        val span: Double
        when {
            starts && (!held || other) -> { hz = heardHz; span = LEAD_CENTS }
            held && string -> { hz = heldHz; span = LEAD_HELD_CENTS }
            else -> return null
        }
        if (estimate != null && estimate.clarity >= MIN_CLARITY && abs(1200.0 * log2(estimate.hz / hz)) <= span) return estimate
        return mpm.harmonicsNear(hz, LEAD_SALIENCE, span)
            // Nothing at the note shown: the string may have been retuned and plucked again.
            ?: if (held && !other && span < LEAD_CENTS) mpm.harmonicsNear(heardHz, LEAD_SALIENCE, LEAD_CENTS) else null
    }

    private val steadyHops = (STEADY_SECONDS * sampleRate / hopSize).roundToInt()
    private val roomHops = (ROOM_AFTER_PLUCK_SECONDS * sampleRate / hopSize).roundToInt()
    /** Mean square of the frames learned as room; 0 before any. */
    private var roomMeanSquare = 0.0

    private val roomRunHops = (TrackerOptions.ROOM_RUN_SECONDS * sampleRate / hopSize).roundToInt()
    private var roomRun = 0
    private var roomLevelMean = 0.0
    private var roomLevelDev = 0.0

    /** Running mean and mean absolute deviation of the level over the current unclear run. */
    private fun trackRoomLevel(levelDb: Double) {
        if (roomRun++ == 0) {
            roomLevelMean = levelDb
            roomLevelDev = 0.0
        } else {
            roomLevelMean += ROOM_STEADY_ALPHA * (levelDb - roomLevelMean)
            roomLevelDev += ROOM_STEADY_ALPHA * (abs(levelDb - roomLevelMean) - roomLevelDev)
        }
    }

    private fun steadyRoom(): Boolean =
        options.roomSteadyDb <= 0.0 || (roomRun >= roomRunHops && roomLevelDev < options.roomSteadyDb)

    /**
     * Not much louder than the room learned so far, or steady for long enough that the room
     * itself has changed (a fan switched on): otherwise one quiet start would lock learning out.
     */
    private fun quietAsRoom(meanSquare: Double): Boolean =
        options.roomGuardDb <= 0.0 || roomMeanSquare == 0.0 || roomRun >= ROOM_CHANGE_RUNS * roomRunHops ||
            10.0 * log10(meanSquare / roomMeanSquare) <= options.roomGuardDb

    /** 50 or 60 Hz, a harmonic, or the half-frequency the detector can report for rich hum. */
    private fun isMains(hz: Double): Boolean = MAINS.any { base ->
        MAINS_MULTIPLES.any { k -> abs(hz / (base * k) - 1.0) < MAINS_TOLERANCE }
    }

    private fun isSubharmonicSlip(cents: Double, held: Double): Boolean {
        val ratio = 2.0.pow(abs(held - cents) / 1200.0)
        val k = kotlin.math.round(ratio)
        return k in 2.0..MAX_SLIP_RATIO && abs(1200.0 * log2(ratio / k)) < SLIP_CENTS
    }

    private fun withoutPitch() {
        // A note starts only from consecutive agreeing hops.
        if (smoothedCents.isNaN()) pendingCount = 0
        if (++hopsWithoutPitch > holdHops) clearNote()
    }

    private fun accept(cents: Double, fromHarmonics: Boolean = false) {
        val harmonicHops = if (fromHarmonics) options.harmonicStartHops else 1
        if (smoothedCents.isNaN()) {
            if (pendingCount > 0 && abs(cents - pending[pendingCount - 1]) > TrackerOptions.START_CENTS) pendingCount = 0
            pending[pendingCount++] = cents
            if (pendingCount >= max(harmonicHops, needed(cents, options.startConfirmHops))) startNote()
            return
        }
        if (abs(cents - smoothedCents) <= JUMP_CENTS) {
            pendingCount = 0
            push(cents)
            smoothedCents += EMA_ALPHA * (median() - smoothedCents)
            return
        }
        // As a string fades into background sound the detector can slip to an integer
        // subharmonic (G3 → G3/3). A real new note at such a ratio needs a new pluck.
        if (!pluckedSinceNote && isSubharmonicSlip(cents, smoothedCents)) {
            withoutPitch()
            return
        }
        if (pendingCount > 0 && abs(cents - pending[pendingCount - 1]) > JUMP_CENTS) pendingCount = 0
        pending[pendingCount++] = cents
        if (pendingCount >= max(harmonicHops, needed(cents, JUMP_CONFIRM_HOPS))) startNote()
    }

    /** Hops a candidate must hold: more when it is far from every known string. */
    private fun needed(cents: Double, base: Int): Int {
        val targets = targetsHz
        if (options.offTargetConfirmHops <= 0 || targets == null || targets.isEmpty()) return base
        val near = targets.any { abs(cents - 1200.0 * log2(it / A4_HZ)) <= OFF_TARGET_CENTS }
        return if (near) base else max(base, options.offTargetConfirmHops)
    }

    /** Replaces the current note with the pending candidate pitches. */
    private fun startNote() {
        pluckedSinceNote = false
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
        /** How long a pitch must sit unplucked to count as hum, and a room unclear to count as noisy. */
        const val STEADY_SECONDS = 1.0
        /** Mains hum is 50 or 60 Hz and harmonics; real notes sit 35–50 ¢ away from these. */
        private val MAINS = listOf(50.0, 60.0)
        private val MAINS_MULTIPLES = listOf(0.5, 1.0, 2.0, 3.0, 4.0)
        private const val MAINS_TOLERANCE = 0.012
        /** Unclear sound louder than this (dBFS) is reported as a noisy room. */
        const val NOISY_DB = -40.0
        private const val SLIP_CENTS = 25.0
        /** Up to the 8th undertone: with hum subtracted a fading E4 can slip to E4 / 7. */
        private const val MAX_SLIP_RATIO = 8.0
        /** With [TrackerOptions.learnRoom], unclear sound this long after the last pluck is learned as the room. */
        const val ROOM_AFTER_PLUCK_SECONDS = 1.5
        private const val ROOM_LEVEL_ALPHA = 0.05
        /** A steady run this many times [TrackerOptions.ROOM_RUN_SECONDS] long is a new room, whatever its level. */
        private const val ROOM_CHANGE_RUNS = 3
        private const val ROOM_STEADY_ALPHA = 0.1
        private const val OFF_TARGET_CENTS = 150.0
        /** [TrackerOptions.stringLead]: hops the listener must be sure (or agree with a clear period) to start a note. */
        const val LEAD_START_HOPS = 3
        /** Hops without a string after which the note shown is dropped, without the usual hold. */
        const val LEAD_RELEASE_HOPS = 6
        /** How far the frequency is searched around the pitch the listener hears (a third of a semitone apart, plus the string's own error). */
        const val LEAD_CENTS = 100.0
        /** How far it is searched around a note already shown: partials of other sounds further away are not the string. */
        const val LEAD_HELD_CENTS = 40.0
        /** Minimum [StringHarmonics] salience of the partials found there. */
        const val LEAD_SALIENCE = 2.0

        private const val A4_HZ = 440.0
        private const val MIN_MEAN_SQUARE = 1e-12
    }
}
