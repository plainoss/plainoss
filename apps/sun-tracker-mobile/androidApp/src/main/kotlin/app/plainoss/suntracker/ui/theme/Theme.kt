package app.plainoss.suntracker.ui.theme

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.plainoss.suntracker.R
import app.plainoss.suntracker.core.SunEvent
import app.plainoss.suntracker.core.SunPhase

/**
 * Sun Tracker palette: a deep twilight ink for structure and a single sun amber accent.
 * Phase colours are shared by every visualisation so a colour always means the same light.
 */
private val Ink = Color(0xFF0B0F1E)
private val InkSurface = Color(0xFF141A2C)
private val InkContainer = Color(0xFF1C2338)
private val InkHigh = Color(0xFF252D46)
private val Mist = Color(0xFFF4F5FA)
private val Amber = Color(0xFFFFB547)
private val AmberDeep = Color(0xFFB45F00)

private val LightColors = lightColorScheme(
    primary = AmberDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE1B5),
    onPrimaryContainer = Color(0xFF3A2000),
    secondary = Color(0xFF4A57A6),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDEE1FF),
    onSecondaryContainer = Color(0xFF111A55),
    tertiary = Color(0xFF8B4B6E),
    background = Mist,
    onBackground = Color(0xFF151A2B),
    surface = Mist,
    onSurface = Color(0xFF151A2B),
    surfaceVariant = Color(0xFFE2E4EE),
    onSurfaceVariant = Color(0xFF4F5672),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAFAFD),
    surfaceContainer = Color(0xFFEEEFF6),
    surfaceContainerHigh = Color(0xFFE8E9F2),
    surfaceContainerHighest = Color(0xFFE1E3ED),
    outline = Color(0xFF7A809A),
    outlineVariant = Color(0xFFCDD0DE),
)

private val DarkColors = darkColorScheme(
    primary = Amber,
    onPrimary = Color(0xFF3A2300),
    primaryContainer = Color(0xFF5A3A00),
    onPrimaryContainer = Color(0xFFFFDDB0),
    secondary = Color(0xFFB6BEFF),
    onSecondary = Color(0xFF1B256B),
    secondaryContainer = Color(0xFF2E3A82),
    onSecondaryContainer = Color(0xFFDEE1FF),
    tertiary = Color(0xFFF2B2D2),
    background = Ink,
    onBackground = Color(0xFFE8EBF5),
    surface = Ink,
    onSurface = Color(0xFFE8EBF5),
    surfaceVariant = InkHigh,
    onSurfaceVariant = Color(0xFFA3AAC4),
    surfaceContainerLowest = Color(0xFF080B16),
    surfaceContainerLow = InkSurface,
    surfaceContainer = InkSurface,
    surfaceContainerHigh = InkContainer,
    surfaceContainerHighest = InkHigh,
    outline = Color(0xFF6E7591),
    outlineVariant = Color(0xFF2E3550),
)

/** Colours for each light phase; identical in light and dark themes. */
@Immutable
object PhaseColors {
    val Night = Color(0xFF0E1430)
    val Astronomical = Color(0xFF1F2858)
    val Nautical = Color(0xFF34418A)
    val Blue = Color(0xFF5468C4)
    val Golden = Color(0xFFF2A341)
    val Day = Color(0xFFFFD98C)
    val Sun = Color(0xFFFFC34D)

    fun of(phase: SunPhase): Color = when (phase) {
        SunPhase.Night -> Night
        SunPhase.AstronomicalTwilight -> Astronomical
        SunPhase.NauticalTwilight -> Nautical
        SunPhase.BlueHour -> Blue
        SunPhase.GoldenHour -> Golden
        SunPhase.Daylight -> Day
    }

    /** Text colour that reads on top of [of]. */
    fun onPhase(phase: SunPhase): Color = when (phase) {
        SunPhase.GoldenHour, SunPhase.Daylight -> Color(0xFF2A1A00)
        else -> Color(0xFFEFF1FF)
    }

    fun ofEvent(event: SunEvent): Color = when (event) {
        SunEvent.AstronomicalDawn, SunEvent.AstronomicalDusk -> Astronomical
        SunEvent.NauticalDawn, SunEvent.NauticalDusk -> Nautical
        SunEvent.CivilDawn, SunEvent.CivilDusk -> Blue
        SunEvent.BlueHourMorningEnd, SunEvent.BlueHourEveningStart -> Color(0xFF7F86D6)
        SunEvent.Sunrise, SunEvent.Sunset -> Color(0xFFF07F4F)
        SunEvent.GoldenHourMorningEnd, SunEvent.GoldenHourEveningStart -> Golden
    }
}

/** Human names used across the app, from string resources. */
object Names {
    @StringRes
    fun phaseRes(phase: SunPhase): Int = when (phase) {
        SunPhase.Night -> R.string.phase_night
        SunPhase.AstronomicalTwilight -> R.string.phase_astronomical_twilight
        SunPhase.NauticalTwilight -> R.string.phase_nautical_twilight
        SunPhase.BlueHour -> R.string.phase_blue_hour
        SunPhase.GoldenHour -> R.string.phase_golden_hour
        SunPhase.Daylight -> R.string.phase_daylight
    }

    /** The phase name as it reads in the middle of a sentence, e.g. "golden hour". */
    @StringRes
    fun phaseInSentenceRes(phase: SunPhase): Int = when (phase) {
        SunPhase.Night -> R.string.phase_night_in_sentence
        SunPhase.AstronomicalTwilight -> R.string.phase_astronomical_twilight_in_sentence
        SunPhase.NauticalTwilight -> R.string.phase_nautical_twilight_in_sentence
        SunPhase.BlueHour -> R.string.phase_blue_hour_in_sentence
        SunPhase.GoldenHour -> R.string.phase_golden_hour_in_sentence
        SunPhase.Daylight -> R.string.phase_daylight_in_sentence
    }

    @StringRes
    fun eventRes(event: SunEvent): Int = when (event) {
        SunEvent.AstronomicalDawn -> R.string.event_astronomical_dawn
        SunEvent.NauticalDawn -> R.string.event_nautical_dawn
        SunEvent.CivilDawn -> R.string.event_civil_dawn
        SunEvent.BlueHourMorningEnd -> R.string.event_blue_hour_morning_end
        SunEvent.Sunrise -> R.string.event_sunrise
        SunEvent.GoldenHourMorningEnd -> R.string.event_golden_hour_morning_end
        SunEvent.GoldenHourEveningStart -> R.string.event_golden_hour_evening_start
        SunEvent.Sunset -> R.string.event_sunset
        SunEvent.BlueHourEveningStart -> R.string.event_blue_hour_evening_start
        SunEvent.CivilDusk -> R.string.event_civil_dusk
        SunEvent.NauticalDusk -> R.string.event_nautical_dusk
        SunEvent.AstronomicalDusk -> R.string.event_astronomical_dusk
    }

    fun phase(resources: Resources, phase: SunPhase): String = resources.getString(phaseRes(phase))

    fun event(resources: Resources, event: SunEvent): String = resources.getString(eventRes(event))

    @Composable
    @ReadOnlyComposable
    fun phase(phase: SunPhase): String = stringResource(phaseRes(phase))

    @Composable
    @ReadOnlyComposable
    fun event(event: SunEvent): String = stringResource(eventRes(event))
}

private val Display = FontFamily.SansSerif

private val AppTypography = Typography().let { base ->
    base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = Display, fontWeight = FontWeight.Light, letterSpacing = (-1.5).sp),
        displayMedium = base.displayMedium.copy(fontFamily = Display, fontWeight = FontWeight.Light, letterSpacing = (-1).sp),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = base.labelSmall.copy(letterSpacing = 0.8.sp),
    )
}

/** Tabular figures so times and angles do not jitter while scrubbing. */
val TabularNumbers: TextStyle = TextStyle(fontFeatureSettings = "tnum")

@Immutable
data class SunExtras(val isDark: Boolean)

val LocalSunExtras = staticCompositionLocalOf { SunExtras(isDark = false) }

@Composable
fun SunTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalSunExtras provides SunExtras(dark)) {
        MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, typography = AppTypography, content = content)
    }
}
