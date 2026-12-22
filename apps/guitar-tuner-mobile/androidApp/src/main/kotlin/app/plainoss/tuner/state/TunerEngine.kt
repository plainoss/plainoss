package app.plainoss.tuner.state

import app.plainoss.tuner.dsp.PitchReading
import app.plainoss.tuner.music.Instrument
import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.music.Tuning
import app.plainoss.tuner.music.Tunings
import kotlin.math.abs
import kotlin.math.roundToInt

enum class PitchState { Idle, Flat, Sharp, InTune }

/** What the display shows for the current moment. */
data class TunerReading(
    val hasSignal: Boolean = false,
    val levelDb: Float = -120f,
    /** String index compared against, or null in chromatic mode. */
    val targetIndex: Int? = null,
    /** MIDI note shown as the big letter: the target string's note, or the nearest note in chromatic mode. */
    val noteMidi: Int? = null,
    /** Signed distance from the target in cents; positive is sharp. 0 without a signal. */
    val cents: Double = 0.0,
    val hz: Double? = null,
    /** Nearest note to what the microphone hears, shown when far from the target. */
    val heardMidi: Int? = null,
    val state: PitchState = PitchState.Idle,
    /**
     * Auto mode heard a note more than a semitone from every string of the tuning (a big
     * retune, an octave error, another instrument): the display shows the heard note and asks
     * the player to pick the string instead of guessing a wrong one.
     */
    val unmatched: Boolean = false,
    /** Pick mode: the heard note is another string's target, so the wrong string was played. */
    val otherString: Int? = null,
    /** Loud sound without a clear pitch for a while: the room drowns the string. */
    val noisy: Boolean = false,
) {
    /** More than a quarter tone away: show "n semitones" guidance instead of a needle position. */
    val farOff: Boolean get() = hasSignal && abs(cents) > 50

    /** Well above the target: warn so the player loosens instead of tightening further. */
    val tooHigh: Boolean get() = hasSignal && !unmatched && cents > 90

    val semitonesOff: Int get() = (abs(cents) / 100).roundToInt()
}

enum class TunerRoute { Tuner, Settings, CustomTuning, Reference }

enum class MicAccess {
    /** Not asked yet, or asked before and the system can ask again. */
    CanAsk,
    Granted,
    /** Refused permanently; only system settings can change it. */
    Blocked,
}

data class TunerUiState(
    val tuning: Tuning = Tunings.default,
    val reading: TunerReading = TunerReading(),
    /** Per string: locked in tune during this tune-up. */
    val done: List<Boolean> = List(Tunings.default.strings) { false },
    /** The string chosen in Pick mode. */
    val selected: Int = 0,
    /** Increments on every lock; the UI plays haptics or a sound when it changes. */
    val lockCount: Int = 0,
    /** Recent cents values for the trace display, oldest first; NaN where there was no pitch. */
    val history: FloatArray = FloatArray(0),
    val settings: TunerSettings = TunerSettings(),
    val customTunings: List<Tuning> = emptyList(),
    val loaded: Boolean = false,
    val problem: InputProblem = InputProblem.None,
    val screen: TunerRoute = TunerRoute.Tuner,
    val customTuningInstrument: Instrument? = null,
) {
    val allDone: Boolean get() = done.isNotEmpty() && done.all { it }

    override fun equals(other: Any?): Boolean = other is TunerUiState && tuning == other.tuning &&
        reading == other.reading && done == other.done && selected == other.selected &&
        lockCount == other.lockCount && history.contentEquals(other.history) &&
        settings == other.settings && customTunings == other.customTunings &&
        loaded == other.loaded && problem == other.problem && screen == other.screen &&
        customTuningInstrument == other.customTuningInstrument

    override fun hashCode(): Int = listOf(
        tuning, reading, done, selected, lockCount, history.contentHashCode(),
        settings, customTunings, loaded, problem, screen, customTuningInstrument,
    ).hashCode()
}

/**
 * Turns pitch readings into tuner state: picks the target string, classifies flat/sharp/in tune,
 * locks a string after it holds in tune, un-locks it when it drifts, and advances in Pick mode.
 * Pure and clock-injected so every rule is unit-testable.
 */
class TunerEngine(
    tuning: Tuning = Tunings.default,
    settings: TunerSettings = TunerSettings(),
    private val historySize: Int = HISTORY_SIZE,
) {
    var tuning: Tuning = tuning
        private set
    var settings: TunerSettings = settings
        private set

    private var done = MutableList(tuning.strings) { false }
    private var selected = 0
    private var lockCount = 0
    private var autoTarget = 0
    private var inTuneSinceMs: Long? = null
    private var driftSinceMs: Long? = null
    /** The string the hold and drift timers belong to; a different target restarts them. */
    private var timerTarget: Int? = null
    private var advanceAtMs: Long? = null
    private val history = FloatArray(historySize) { Float.NaN }
    private var historyLen = 0
    private var reading = TunerReading()
    private var lastNoteMidi: Int? = null

    val state: TunerUiState
        get() = TunerUiState(tuning, reading, done.toList(), selected, lockCount, historySnapshot())

    /** Applies new settings. A changed reference pitch clears progress; a mode change keeps it. */
    fun updateSettings(new: TunerSettings) {
        if (new.a4 != settings.a4) clearProgress()
        if (new.mode != settings.mode || new.toleranceCents != settings.toleranceCents) resetHoldTimers()
        settings = new
    }

    fun setTuning(new: Tuning) {
        if (new == tuning) return
        tuning = new
        lastNoteMidi = null
        done = MutableList(new.strings) { false }
        selected = 0
        autoTarget = 0
        clearTimers()
    }

    fun select(index: Int) {
        if (index in 0 until tuning.strings) {
            selected = index
            advanceAtMs = null
            resetHoldTimers()
        }
    }

    /** Starts a fresh tune-up: all strings unchecked. */
    fun clearProgress() {
        done = MutableList(tuning.strings) { false }
        clearTimers()
    }

    fun onReading(r: PitchReading, nowMs: Long): TunerUiState {
        advanceAtMs?.let { if (nowMs >= it) advanceToNextUndone() }
        val hz = r.hz
        if (hz == null) {
            val idle = idleTarget()
            reading = TunerReading(levelDb = r.levelDb, targetIndex = idle, noteMidi = idle?.let { tuning.notes[it] } ?: lastNoteMidi, noisy = r.noisy)
            inTuneSinceMs = null
            driftSinceMs = null
            pushHistory(Float.NaN)
            return state
        }
        val a4 = settings.a4.toDouble()
        val heard = Pitches.nearest(hz, a4)
        val midi = Pitches.midi(hz, a4)
        val unmatched = settings.mode == DetectMode.Auto && tuning.notes.none { abs(midi - it) <= MATCH_SEMITONES }
        val (target, noteMidi) = when {
            settings.mode == DetectMode.Chromatic || unmatched -> null to heard
            settings.mode == DetectMode.Pick -> selected to tuning.notes[selected]
            else -> nearestString(hz, a4).let { it to tuning.notes[it] }
        }
        val otherString = if (settings.mode == DetectMode.Pick) {
            tuning.notes.indices.firstOrNull { it != selected && tuning.notes[it] != tuning.notes[selected] && abs(midi - tuning.notes[it]) <= 0.3 }
        } else {
            null
        }
        val cents = Pitches.cents(hz, Pitches.hz(noteMidi, a4))
        val tol = settings.toleranceCents.toDouble()
        val state = when {
            // Not a string of this tuning: neutral, never green, so it cannot read as "in tune".
            unmatched -> PitchState.Idle
            abs(cents) <= tol -> PitchState.InTune
            cents < 0 -> PitchState.Flat
            else -> PitchState.Sharp
        }
        reading = TunerReading(true, r.levelDb, target, noteMidi, cents, hz, heard, state, unmatched, otherString)
        lastNoteMidi = noteMidi
        pushHistory(cents.toFloat())
        if (target != null && otherString == null) applyLockRules(target, cents, tol, nowMs) else resetHoldTimers()
        return this.state
    }

    private fun idleTarget(): Int? = when (settings.mode) {
        DetectMode.Chromatic -> null
        DetectMode.Pick -> selected
        DetectMode.Auto -> null
    }

    private fun nearestString(hz: Double, a4: Double): Int {
        val midi = Pitches.midi(hz, a4)
        val best = tuning.notes.indices.minBy { abs(midi - tuning.notes[it]) }
        // Hysteresis: stay on the current string unless another is clearly closer, so a string
        // half-way between two targets does not flicker between them.
        val currentDist = abs(midi - tuning.notes.getOrElse(autoTarget) { tuning.notes[best] })
        val bestDist = abs(midi - tuning.notes[best])
        if (best != autoTarget && currentDist - bestDist > 0.3) autoTarget = best
        if (autoTarget !in tuning.notes.indices) autoTarget = best
        return autoTarget
    }

    private fun applyLockRules(target: Int, cents: Double, tol: Double, nowMs: Long) {
        if (target != timerTarget) {
            resetHoldTimers()
            timerTarget = target
        }
        if (abs(cents) <= tol) {
            driftSinceMs = null
            val since = inTuneSinceMs ?: nowMs.also { inTuneSinceMs = it }
            if (!done[target] && nowMs - since >= LOCK_HOLD_MS) lock(target, nowMs)
        } else {
            inTuneSinceMs = null
            // A locked string that drifts clearly out (new strings stretch) is un-checked again.
            if (done[target] && abs(cents) > maxOf(2 * tol, 6.0)) {
                val since = driftSinceMs ?: nowMs.also { driftSinceMs = it }
                if (nowMs - since >= DRIFT_MS) {
                    setDone(target, false)
                    driftSinceMs = null
                }
            }
        }
    }

    private fun lock(target: Int, nowMs: Long) {
        setDone(target, true)
        lockCount++
        inTuneSinceMs = null
        if (settings.mode == DetectMode.Pick && settings.autoAdvance && target == selected && !done.all { it }) {
            advanceAtMs = nowMs + ADVANCE_DELAY_MS
        }
    }

    /**
     * In Auto mode strings with the same note (12-string unison pairs) cannot be told apart,
     * so they are checked and un-checked together; Pick mode keeps them separate.
     */
    private fun setDone(target: Int, value: Boolean) {
        if (settings.mode == DetectMode.Auto) {
            val note = tuning.notes[target]
            tuning.notes.forEachIndexed { i, n -> if (n == note) done[i] = value }
        } else {
            done[target] = value
        }
    }

    private fun resetHoldTimers() {
        inTuneSinceMs = null
        driftSinceMs = null
        timerTarget = null
    }

    private fun advanceToNextUndone() {
        advanceAtMs = null
        resetHoldTimers()
        val n = tuning.strings
        for (k in 1..n) {
            val j = (selected + k) % n
            if (!done[j]) { selected = j; return }
        }
    }

    private fun clearTimers() {
        resetHoldTimers()
        advanceAtMs = null
    }

    private fun pushHistory(v: Float) {
        if (historyLen < historySize) {
            history[historyLen++] = v
        } else {
            history.copyInto(history, 0, 1, historySize)
            history[historySize - 1] = v
        }
    }

    private fun historySnapshot(): FloatArray = history.copyOf(historyLen)

    companion object {
        const val LOCK_HOLD_MS = 450L
        const val DRIFT_MS = 400L
        const val ADVANCE_DELAY_MS = 700L
        const val HISTORY_SIZE = 240

        /** Auto mode only names a string when the heard note is within this many semitones of it. */
        const val MATCH_SEMITONES = 1.0
    }
}
