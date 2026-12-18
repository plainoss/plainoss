package app.plainoss.tuner.ui

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.plainoss.tuner.R
import app.plainoss.tuner.music.Instrument
import app.plainoss.tuner.music.NoteNaming
import app.plainoss.tuner.music.Tuning
import app.plainoss.tuner.state.ReadingA11y
import app.plainoss.tuner.state.StrobeHint
import app.plainoss.tuner.state.TunerHint

@StringRes
private fun presetNameRes(id: String): Int? = when (id) {
    "std" -> R.string.tuning_std
    "dropd" -> R.string.tuning_dropd
    "half" -> R.string.tuning_half
    "dstd" -> R.string.tuning_dstd
    "dropc" -> R.string.tuning_dropc
    "dadgad" -> R.string.tuning_dadgad
    "openg" -> R.string.tuning_openg
    "opend" -> R.string.tuning_opend
    "opene" -> R.string.tuning_opene
    "openc" -> R.string.tuning_openc
    "std7" -> R.string.tuning_std7
    "bass4" -> R.string.tuning_bass4
    "bass5" -> R.string.tuning_bass5
    "bass6" -> R.string.tuning_bass6
    "bassdropd" -> R.string.tuning_bassdropd
    "basshalf" -> R.string.tuning_basshalf
    "uke" -> R.string.tuning_uke
    "ukelow" -> R.string.tuning_ukelow
    "ukeD" -> R.string.tuning_ukeD
    "ukebari" -> R.string.tuning_ukebari
    else -> null
}

@Composable
internal fun tuningName(t: Tuning): String =
    if (t.custom) t.name else presetNameRes(t.id)?.let { stringResource(it) } ?: t.name

@Composable
internal fun instrumentName(i: Instrument): String = stringResource(
    when (i) {
        Instrument.Guitar -> R.string.instrument_guitar
        Instrument.Bass -> R.string.instrument_bass
        Instrument.Ukulele -> R.string.instrument_ukulele
    },
)

/** The guidance line under the display: what to do next, in words. */
@Composable
internal fun hintText(hint: TunerHint): String = when (hint) {
    TunerHint.TooNoisy -> stringResource(R.string.hint_too_noisy)
    TunerHint.ChromaticIdle -> stringResource(R.string.hint_chromatic)
    TunerHint.AllDone -> stringResource(R.string.hint_all_done)
    is TunerHint.PlayString -> stringResource(R.string.hint_play_string, hint.stringNumber, hint.noteName)
    TunerHint.PlayAny -> stringResource(R.string.hint_play_any)
    is TunerHint.NotAString -> stringResource(R.string.hint_not_a_string, hint.heardNoteName)
    is TunerHint.OtherString -> stringResource(R.string.hint_other_string, hint.stringNumber, hint.noteName)
    is TunerHint.TooHigh -> pluralString(R.plurals.hint_too_high, hint.semitones)
    is TunerHint.FarLow -> pluralString(R.plurals.hint_far_low, hint.semitones)
    TunerHint.InTune -> stringResource(R.string.hint_in_tune)
    TunerHint.Hold -> stringResource(R.string.hint_hold)
    TunerHint.TuneUp -> stringResource(R.string.hint_tune_up) + " ↑"
    TunerHint.TuneDown -> stringResource(R.string.hint_tune_down) + " ↓"
}

@Composable
internal fun strobeHintText(hint: StrobeHint): String = when (hint) {
    StrobeHint.Still -> stringResource(R.string.strobe_still)
    StrobeHint.DriftLeft -> stringResource(R.string.strobe_left)
    StrobeHint.DriftRight -> stringResource(R.string.strobe_right)
    is StrobeHint.Base -> hintText(hint.hint)
}

@Composable
private fun pluralString(@PluralsRes id: Int, count: Int): String =
    pluralStringResource(id, count, count)

/** Screen-reader summary of the reading. */
@Composable
internal fun readingDescription(a11y: ReadingA11y, hint: TunerHint): String = when (a11y) {
    ReadingA11y.NoSignal -> stringResource(R.string.a11y_no_signal)
    ReadingA11y.TooNoisy -> stringResource(R.string.hint_too_noisy)
    is ReadingA11y.Unmatched -> stringResource(R.string.hint_not_a_string, a11y.noteName)
    is ReadingA11y.OtherString ->
        if (hint is TunerHint.OtherString) stringResource(R.string.hint_other_string, hint.stringNumber, hint.noteName)
        else a11y.noteName
    is ReadingA11y.TooHigh -> "${a11y.noteName}, ${pluralString(R.plurals.hint_too_high, a11y.semitones)}"
    is ReadingA11y.InTune -> stringResource(R.string.a11y_in_tune, a11y.noteName)
    is ReadingA11y.Flat -> stringResource(R.string.a11y_flat, a11y.noteName, a11y.roundedCents)
    is ReadingA11y.Sharp -> stringResource(R.string.a11y_sharp, a11y.noteName, a11y.roundedCents)
}
