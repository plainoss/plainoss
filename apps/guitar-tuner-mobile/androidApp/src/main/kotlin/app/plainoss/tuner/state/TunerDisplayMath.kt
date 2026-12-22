package app.plainoss.tuner.state

import app.plainoss.tuner.music.NoteName
import app.plainoss.tuner.music.NoteNaming
import app.plainoss.tuner.music.Tuning
import kotlin.math.abs
import kotlin.math.roundToLong

/** Letter, accidental and octave split for large display. */
data class NoteParts(
    val letter: String,
    val accidental: String,
    val octave: String,
)

/** Typed guidance message beneath the pitch display. */
sealed interface TunerHint {
    data object TooNoisy : TunerHint
    data object ChromaticIdle : TunerHint
    data object AllDone : TunerHint
    data class PlayString(val stringNumber: Int, val noteName: String) : TunerHint
    data object PlayAny : TunerHint
    data class NotAString(val heardNoteName: String) : TunerHint
    data class OtherString(val stringNumber: Int, val noteName: String) : TunerHint
    data class TooHigh(val semitones: Int) : TunerHint
    data class FarLow(val semitones: Int) : TunerHint
    data object InTune : TunerHint
    data object Hold : TunerHint
    data object TuneUp : TunerHint
    data object TuneDown : TunerHint
}

/** Typed strobe-specific guidance (delegates to [Base] when silent, far off, or outside ±1¢ in tune). */
sealed interface StrobeHint {
    data object Still : StrobeHint
    data object DriftLeft : StrobeHint
    data object DriftRight : StrobeHint
    data class Base(val hint: TunerHint) : StrobeHint
}

/** Typed screen-reader summary of the pitch reading, rounded to 5¢ increments. */
sealed interface ReadingA11y {
    data object NoSignal : ReadingA11y
    data object TooNoisy : ReadingA11y
    data class Unmatched(val noteName: String) : ReadingA11y
    data class OtherString(val noteName: String) : ReadingA11y
    data class TooHigh(val noteName: String, val semitones: Int) : ReadingA11y
    data class InTune(val noteName: String) : ReadingA11y
    data class Flat(val noteName: String, val roundedCents: Int) : ReadingA11y
    data class Sharp(val noteName: String, val roundedCents: Int) : ReadingA11y
}

/**
 * Shared display math, text formatting, validation bounds, and accessibility derivation used by both
 * Android Compose and iOS SwiftUI.
 */
object TunerDisplayMath {
    /** The tracker hears 27–1600 Hz, so custom notes stay within A0 (21) … G6 (91). */
    const val MIN_NOTE = 21
    const val MAX_NOTE = 91
    const val MAX_CUSTOM_TUNING_NAME_LENGTH = 32
    const val HISTORY_SIZE = TunerEngine.HISTORY_SIZE

    /**
     * Needle angle in degrees for a cents offset. Non-linear: the last ±10 ¢, where players
     * actually work, take half of the ±60° arc, so the fine zone is readable at arm's length.
     */
    fun dialAngle(cents: Float): Float {
        val a = abs(cents).coerceAtMost(55f)
        val deg = if (a <= 10f) a * 3f else 30f + (a - 10f) * 0.75f
        return if (cents < 0f) -deg else deg
    }

    /** Normalized 0..1 microphone input level for the pulsing listening dot. */
    fun listeningDotLevel(levelDb: Float): Float = ((levelDb + 60f) / 50f).coerceIn(0f, 1f)

    /** Normalized 0..1 intensity of cents offset for the Field display background tint. */
    fun fieldMagnitude(cents: Double): Float = (abs(cents) / 50.0).coerceIn(0.0, 1.0).toFloat()

    /** Alpha for the Field display state overlay. */
    fun fieldAccentAlpha(reading: TunerReading): Float = when {
        !reading.hasSignal -> 0f
        reading.state == PitchState.InTune -> 0.55f
        else -> 0.25f + 0.5f * fieldMagnitude(reading.cents)
    }

    /** Vertical level-line offset in dp/pt for the Field display. */
    fun fieldLevelOffset(reading: TunerReading): Float =
        if (reading.hasSignal) (-reading.cents).toFloat().coerceIn(-60f, 60f) * 2.6f else 0f

    /** Which string peg (0-based) should appear active on the headstock, or null when idle/chromatic. */
    fun activeStringIndex(reading: TunerReading, mode: DetectMode, selected: Int): Int? = when (mode) {
        DetectMode.Chromatic -> null
        DetectMode.Pick -> selected
        DetectMode.Auto -> if (reading.hasSignal) reading.targetIndex else null
    }

    /** Strips delimiter/newline characters and caps length at [MAX_CUSTOM_TUNING_NAME_LENGTH] chars. */
    fun sanitizeCustomTuningName(raw: String): String =
        raw.replace('\n', ' ')
            .replace('\r', ' ')
            .replace('|', ' ')
            .take(MAX_CUSTOM_TUNING_NAME_LENGTH)

    /** Fixed-point formatting without platform formatters: 1.25 → "1.3" for [decimals] = 1. */
    fun fixed(value: Double, decimals: Int): String {
        var scale = 1L
        repeat(decimals) { scale *= 10 }
        val scaled = (abs(value) * scale).roundToLong()
        val whole = scaled / scale
        val frac = scaled % scale
        val sign = if (value < 0 && scaled != 0L) "-" else ""
        return if (decimals == 0) "$sign$whole" else "$sign$whole.${frac.toString().padStart(decimals, '0')}"
    }

    /**
     * Cents readout with a true minus sign. Whole cents by default; [fine] (±1¢ precision) adds
     * one decimal near the target for setup work.
     */
    fun centsText(reading: TunerReading, fine: Boolean = false): String {
        if (!reading.hasSignal) return "—"
        val c = reading.cents
        val body = if (fine && abs(c) < 10) fixed(abs(c), 1) else fixed(abs(c), 0)
        val sign = when {
            body.all { it == '0' || it == '.' } -> "±"
            c > 0 -> "+"
            else -> "−"
        }
        return "$sign$body¢"
    }

    fun hzText(hz: Double): String = fixed(hz, 1) + " Hz"

    fun noteParts(midi: Int, naming: NoteNaming): NoteParts {
        val n = NoteName.of(midi)
        val text = naming.letter(n.pitchClass)
        val acc = if (text.endsWith("♯")) "♯" else ""
        return NoteParts(text.removeSuffix("♯"), acc, n.octave.toString())
    }

    fun resolveHint(
        reading: TunerReading,
        tuning: Tuning,
        mode: DetectMode,
        selected: Int,
        lockedCurrent: Boolean,
        allDone: Boolean,
        naming: NoteNaming,
    ): TunerHint = when {
        !reading.hasSignal -> when {
            reading.noisy -> TunerHint.TooNoisy
            mode == DetectMode.Chromatic -> TunerHint.ChromaticIdle
            allDone -> TunerHint.AllDone
            mode == DetectMode.Pick -> {
                val safeIndex = selected.coerceIn(0, tuning.notes.lastIndex)
                TunerHint.PlayString(
                    stringNumber = tuning.stringNumber(safeIndex),
                    noteName = naming.name(tuning.notes[safeIndex]),
                )
            }
            else -> TunerHint.PlayAny
        }
        reading.unmatched -> TunerHint.NotAString(
            heardNoteName = reading.heardMidi?.let { naming.name(it) } ?: "",
        )
        reading.otherString != null -> {
            val other = reading.otherString
            TunerHint.OtherString(
                stringNumber = tuning.stringNumber(other),
                noteName = naming.name(tuning.notes[other]),
            )
        }
        reading.tooHigh -> TunerHint.TooHigh(reading.semitonesOff)
        reading.farOff && reading.cents < 0 -> TunerHint.FarLow(reading.semitonesOff)
        reading.state == PitchState.InTune ->
            if (mode == DetectMode.Chromatic || lockedCurrent) TunerHint.InTune else TunerHint.Hold
        reading.cents < 0 -> TunerHint.TuneUp
        else -> TunerHint.TuneDown
    }

    fun resolveStrobeHint(reading: TunerReading, baseHint: TunerHint): StrobeHint = when {
        !reading.hasSignal || reading.farOff -> StrobeHint.Base(baseHint)
        reading.state == PitchState.InTune && abs(reading.cents) < 1.0 -> StrobeHint.Still
        reading.state == PitchState.InTune -> StrobeHint.Base(baseHint)
        reading.cents < 0 -> StrobeHint.DriftLeft
        else -> StrobeHint.DriftRight
    }

    /** Screen-reader summary rounded to 5¢ so live announcements don't spam every frame. */
    fun resolveReadingA11y(reading: TunerReading, naming: NoteNaming): ReadingA11y {
        if (!reading.hasSignal) {
            return if (reading.noisy) ReadingA11y.TooNoisy else ReadingA11y.NoSignal
        }
        val midi = reading.noteMidi ?: return ReadingA11y.NoSignal
        val note = naming.name(midi)
        if (reading.unmatched || reading.state == PitchState.Idle) {
            val heard = reading.heardMidi?.let { naming.name(it) } ?: note
            return ReadingA11y.Unmatched(heard)
        }
        if (reading.otherString != null) {
            val heard = reading.heardMidi?.let { naming.name(it) } ?: note
            return ReadingA11y.OtherString(heard)
        }
        if (reading.tooHigh) {
            return ReadingA11y.TooHigh(note, reading.semitonesOff)
        }
        val rounded = maxOf(5, ((abs(reading.cents) + 2.5) / 5).toInt() * 5)
        return when (reading.state) {
            PitchState.InTune -> ReadingA11y.InTune(note)
            PitchState.Flat -> ReadingA11y.Flat(note, rounded)
            PitchState.Sharp -> ReadingA11y.Sharp(note, rounded)
            PitchState.Idle -> ReadingA11y.Unmatched(note)
        }
    }
}
