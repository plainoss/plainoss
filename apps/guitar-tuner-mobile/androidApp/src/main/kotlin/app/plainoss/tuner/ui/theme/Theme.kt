package app.plainoss.tuner.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.plainoss.tuner.state.PitchState
import app.plainoss.tuner.state.ThemeChoice

/** Tuner-specific colours: the three pitch states plus the surfaces the displays draw on. */
@Immutable
data class TunerColors(
    val background: Color,
    val surface: Color,
    val surface2: Color,
    val onSurface: Color,
    val muted: Color,
    val track: Color,
    val flat: Color,
    val sharp: Color,
    val tuned: Color,
    val onTuned: Color,
    val isDark: Boolean,
) {
    fun of(state: PitchState): Color = when (state) {
        PitchState.Idle -> muted
        PitchState.Flat -> flat
        PitchState.Sharp -> sharp
        PitchState.InTune -> tuned
    }
}

private val Dark = TunerColors(
    background = Color(0xFF0E1114),
    surface = Color(0xFF181C21),
    surface2 = Color(0xFF232830),
    onSurface = Color(0xFFEEF1F3),
    muted = Color(0xFF8B949D),
    track = Color(0xFF4A535C),
    flat = Color(0xFFF2A541),
    sharp = Color(0xFF7DA8FF),
    tuned = Color(0xFF43DE9B),
    onTuned = Color(0xFF06140E),
    isDark = true,
)
private val Black = Dark.copy(
    background = Color.Black,
    surface = Color(0xFF111316),
    surface2 = Color(0xFF1B1F24),
)
private val Light = TunerColors(
    background = Color(0xFFF4F6F5),
    surface = Color(0xFFFFFFFF),
    surface2 = Color(0xFFE6EBE8),
    onSurface = Color(0xFF13171A),
    muted = Color(0xFF5E6870),
    track = Color(0xFFB7C0C6),
    flat = Color(0xFFC46F00),
    sharp = Color(0xFF2F64D8),
    tuned = Color(0xFF0E8A5A),
    onTuned = Color(0xFFFFFFFF),
    isDark = false,
)

val LocalTunerColors = staticCompositionLocalOf { Dark }

object TunerType {
    val note = TextStyle(fontWeight = FontWeight.Black, fontSize = 96.sp, letterSpacing = (-2).sp)
    val readout = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 26.sp)
    val small = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp)
    val hint = TextStyle(fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 24.sp)
}

@Composable
fun TunerTheme(choice: ThemeChoice, content: @Composable () -> Unit) {
    val colors = when (choice) {
        ThemeChoice.Light -> Light
        ThemeChoice.Dark -> Dark
        ThemeChoice.Black -> Black
        ThemeChoice.System -> if (isSystemInDarkTheme()) Dark else Light
    }
    val scheme = if (colors.isDark) {
        darkColorScheme(
            primary = colors.tuned,
            onPrimary = colors.onTuned,
            background = colors.background,
            onBackground = colors.onSurface,
            surface = colors.background,
            onSurface = colors.onSurface,
            surfaceContainer = colors.surface,
            surfaceContainerLow = colors.surface,
            surfaceContainerHigh = colors.surface2,
            surfaceVariant = colors.surface2,
            onSurfaceVariant = colors.muted,
            secondaryContainer = colors.surface2,
            onSecondaryContainer = colors.onSurface,
            outline = colors.track,
            outlineVariant = colors.surface2,
        )
    } else {
        lightColorScheme(
            primary = colors.tuned,
            onPrimary = colors.onTuned,
            background = colors.background,
            onBackground = colors.onSurface,
            surface = colors.background,
            onSurface = colors.onSurface,
            surfaceContainer = colors.surface,
            surfaceContainerLow = colors.surface,
            surfaceContainerHigh = colors.surface2,
            surfaceVariant = colors.surface2,
            onSurfaceVariant = colors.muted,
            secondaryContainer = colors.surface2,
            onSecondaryContainer = colors.onSurface,
            outline = colors.track,
            outlineVariant = colors.surface2,
        )
    }
    CompositionLocalProvider(LocalTunerColors provides colors) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
