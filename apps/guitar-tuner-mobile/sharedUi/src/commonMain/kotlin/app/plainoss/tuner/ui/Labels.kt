package app.plainoss.tuner.ui

import androidx.compose.runtime.Composable
import app.plainoss.tuner.music.Instrument
import app.plainoss.tuner.music.NoteName
import app.plainoss.tuner.music.NoteNaming
import app.plainoss.tuner.music.Tuning
import app.plainoss.tuner.state.DetectMode
import app.plainoss.tuner.state.TunerReading
import app.plainoss.tuner.ui.res.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.roundToLong

/** Fixed-point formatting without platform formatters: 1.25 → "1.3" for [decimals] = 1. */
internal fun fixed(value: Double, decimals: Int): String {
    var scale = 1L
    repeat(decimals) { scale *= 10 }
    val scaled = (abs(value) * scale).roundToLong()
    val whole = scaled / scale
    val frac = scaled % scale
    val sign = if (value < 0 && scaled != 0L) "-" else ""
    return if (decimals == 0) "$sign$whole" else "$sign$whole.${frac.toString().padStart(decimals, '0')}"
}

/**
 * Cents readout with a true minus sign. Whole cents by default: a phone microphone does not
 * justify tenths, which only invite chasing the needle. [fine] (±1¢ precision) adds one decimal
 * near the target for setup work.
 */
internal fun centsText(r: TunerReading, fine: Boolean = false): String {
    if (!r.hasSignal) return "—"
    val c = r.cents
    val body = if (fine && abs(c) < 10) fixed(abs(c), 1) else fixed(abs(c), 0)
    val sign = when {
        body.all { it == '0' || it == '.' } -> "±"
        c > 0 -> "+"
        else -> "−"
    }
    return "$sign$body¢"
}

internal fun hzText(hz: Double): String = fixed(hz, 1) + " Hz"

/** Letter, accidental and octave split for large display. */
internal data class NoteParts(val letter: String, val accidental: String, val octave: String)

internal fun noteParts(midi: Int, naming: NoteNaming): NoteParts {
    val n = NoteName.of(midi)
    val text = naming.letter(n.pitchClass)
    val acc = if (text.endsWith("♯")) "♯" else ""
    return NoteParts(text.removeSuffix("♯"), acc, n.octave.toString())
}

internal fun noteText(midi: Int, naming: NoteNaming): String = naming.name(midi)

private val presetNames: Map<String, StringResource> = mapOf(
    "std" to Res.string.tuning_std, "dropd" to Res.string.tuning_dropd, "half" to Res.string.tuning_half,
    "dstd" to Res.string.tuning_dstd, "dropc" to Res.string.tuning_dropc, "dadgad" to Res.string.tuning_dadgad,
    "openg" to Res.string.tuning_openg, "opend" to Res.string.tuning_opend, "opene" to Res.string.tuning_opene,
    "openc" to Res.string.tuning_openc, "std7" to Res.string.tuning_std7, "bass4" to Res.string.tuning_bass4,
    "bass5" to Res.string.tuning_bass5, "bass6" to Res.string.tuning_bass6, "bassdropd" to Res.string.tuning_bassdropd,
    "basshalf" to Res.string.tuning_basshalf, "uke" to Res.string.tuning_uke, "ukelow" to Res.string.tuning_ukelow,
    "ukeD" to Res.string.tuning_ukeD, "ukebari" to Res.string.tuning_ukebari,
)

@Composable
internal fun tuningName(t: Tuning): String =
    if (t.custom) t.name else presetNames[t.id]?.let { stringResource(it) } ?: t.name

@Composable
internal fun instrumentName(i: Instrument): String = stringResource(
    when (i) {
        Instrument.Guitar -> Res.string.instrument_guitar
        Instrument.Bass -> Res.string.instrument_bass
        Instrument.Ukulele -> Res.string.instrument_ukulele
    },
)

/** The guidance line under the display: what to do next, in words. */
@Composable
internal fun hintText(
    r: TunerReading,
    tuning: Tuning,
    mode: DetectMode,
    selected: Int,
    lockedCurrent: Boolean,
    allDone: Boolean,
    naming: NoteNaming,
): String = when {
    !r.hasSignal -> when {
        r.noisy -> stringResource(Res.string.hint_too_noisy)
        mode == DetectMode.Chromatic -> stringResource(Res.string.hint_chromatic)
        allDone -> stringResource(Res.string.hint_all_done)
        mode == DetectMode.Pick -> stringResource(
            Res.string.hint_play_string, tuning.stringNumber(selected), noteText(tuning.notes[selected], naming),
        )
        else -> stringResource(Res.string.hint_play_any)
    }
    r.unmatched -> stringResource(Res.string.hint_not_a_string, r.heardMidi?.let { noteText(it, naming) } ?: "")
    r.otherString != null -> r.otherString!!.let { o -> stringResource(Res.string.hint_other_string, tuning.stringNumber(o), noteText(tuning.notes[o], naming)) }
    r.tooHigh -> pluralStringResource(Res.plurals.hint_too_high, r.semitonesOff, r.semitonesOff)
    r.farOff && r.cents < 0 -> pluralStringResource(Res.plurals.hint_far_low, r.semitonesOff, r.semitonesOff)
    r.state == app.plainoss.tuner.state.PitchState.InTune ->
        if (mode == DetectMode.Chromatic || lockedCurrent) stringResource(Res.string.hint_in_tune) else stringResource(Res.string.hint_hold)
    r.cents < 0 -> stringResource(Res.string.hint_tune_up) + " ↑"
    else -> stringResource(Res.string.hint_tune_down) + " ↓"
}

/** Screen-reader summary of the reading. */
@Composable
internal fun readingDescription(r: TunerReading, naming: NoteNaming): String {
    val midi = r.noteMidi
    if (!r.hasSignal || midi == null) return stringResource(Res.string.a11y_no_signal)
    val note = noteText(midi, naming)
    // Rounded to 5 cents: the display is a live region, and exact cents would make a screen
    // reader announce a change dozens of times a second.
    val c = maxOf(5, ((abs(r.cents) + 2.5) / 5).toInt() * 5)
    return when (r.state) {
        app.plainoss.tuner.state.PitchState.InTune -> stringResource(Res.string.a11y_in_tune, note)
        app.plainoss.tuner.state.PitchState.Flat -> stringResource(Res.string.a11y_flat, note, c)
        else -> stringResource(Res.string.a11y_sharp, note, c)
    }
}
