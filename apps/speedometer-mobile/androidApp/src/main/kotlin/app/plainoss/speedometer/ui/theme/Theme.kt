package app.plainoss.speedometer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Instrument palette: black, a warm white ink, one amber accent, red only past the limit,
 * green sparingly for a good GPS fix. Dark only: the app is read in a car at night.
 */
@Immutable
data class SpeedColors(
    val background: Color,
    /** Raised surfaces: chips, tiles, buttons. */
    val surface1: Color,
    val surface2: Color,
    val surface3: Color,
    /** Bottom sheets. */
    val sheet: Color,
    val line: Color,
    val ink: Color,
    val muted: Color,
    /** Digits while the fix is stale. */
    val dim: Color,
    /** Empty part of bars. */
    val track: Color,
    val amber: Color,
    val onAmber: Color,
    val red: Color,
    val onRed: Color,
    val green: Color,
)

private val Ink = Color(0xFFEEF1EE)
private val Muted = Color(0xFF969F9B)
private val Amber = Color(0xFFFFB547)
private val Red = Color(0xFFFF5A4E)
private val Green = Color(0xFF5FD39A)

/** True black (#000), the AMOLED default. */
val TrueBlackColors = SpeedColors(
    background = Color.Black,
    surface1 = Color(0xFF13171A),
    surface2 = Color(0xFF1B2024),
    surface3 = Color(0xFF242A2F),
    sheet = Color(0xFF14181B),
    line = Color(0xFF262C31),
    ink = Ink,
    muted = Muted,
    dim = Color(0xFF828B87),
    track = Color(0xFF22282C),
    amber = Amber,
    onAmber = Color(0xFF1A1206),
    red = Red,
    onRed = Color(0xFF1A0605),
    green = Green,
)

/** "True black" off: a very dark grey (#0A0C0E). */
val DarkGreyColors = TrueBlackColors.copy(
    background = Color(0xFF0A0C0E),
    surface1 = Color(0xFF15191C),
    surface2 = Color(0xFF1C2125),
    surface3 = Color(0xFF232A2F),
    sheet = Color(0xFF171B1E),
)

val LocalSpeedColors = staticCompositionLocalOf { TrueBlackColors }

/**
 * Condensed system face for numerals and labels (Roboto Condensed on most Android phones);
 * no bundled fonts. Always combine with [TabularNumbers].
 */
val NumeralFamily: FontFamily = FontFamily(
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Light),
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Normal),
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Medium),
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.SemiBold),
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Bold),
)

/** Average advance of a [NumeralFamily] digit in em, for sizing the speed to fit its box. */
const val DigitAdvanceEm: Float = 0.56f

/** Tabular figures so digits never jitter as the speed changes. */
val TabularNumbers: TextStyle = TextStyle(fontFeatureSettings = "tnum")

/** Big speed digits; the size is set by the gauge to fit its box. */
val NumeralStyle: TextStyle = TextStyle(
    fontFamily = NumeralFamily,
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = "tnum",
    letterSpacing = (-0.02).sp,
)

/** Condensed small caps-like labels: unit, chips, button titles. */
val LabelStyle: TextStyle = TextStyle(
    fontFamily = NumeralFamily,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
    letterSpacing = 0.6.sp,
)

private val AppTypography = Typography().let { base ->
    base.copy(
        headlineSmall = base.headlineSmall.copy(fontFamily = NumeralFamily, fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontFamily = NumeralFamily, fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.Medium),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

object SpeedTheme {
    val colors: SpeedColors
        @Composable @ReadOnlyComposable get() = LocalSpeedColors.current
}

@Composable
fun SpeedTheme(trueBlack: Boolean = true, content: @Composable () -> Unit) {
    val colors = if (trueBlack) TrueBlackColors else DarkGreyColors
    val scheme = darkColorScheme(
        primary = colors.amber,
        onPrimary = colors.onAmber,
        primaryContainer = Color(0xFF2A2214),
        onPrimaryContainer = colors.amber,
        secondary = colors.ink,
        onSecondary = colors.background,
        secondaryContainer = colors.surface2,
        onSecondaryContainer = colors.ink,
        background = colors.background,
        onBackground = colors.ink,
        surface = colors.background,
        onSurface = colors.ink,
        surfaceVariant = colors.surface2,
        onSurfaceVariant = colors.muted,
        surfaceContainerLowest = colors.background,
        surfaceContainerLow = colors.surface1,
        surfaceContainer = colors.sheet,
        surfaceContainerHigh = colors.surface2,
        surfaceContainerHighest = colors.surface3,
        outline = Color(0xFF4A5258),
        outlineVariant = colors.line,
        error = colors.red,
        onError = colors.onRed,
    )
    CompositionLocalProvider(LocalSpeedColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
    }
}
