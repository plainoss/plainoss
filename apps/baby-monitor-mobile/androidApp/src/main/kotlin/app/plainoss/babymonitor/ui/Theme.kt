package app.plainoss.babymonitor.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Typography
import androidx.compose.material3.Shapes
import app.plainoss.babymonitor.session.AppState
import app.plainoss.babymonitor.session.isNightHour
import androidx.compose.foundation.shape.RoundedCornerShape

/**
 * Two palettes. Moonlight is the app's identity: deep indigo with warm amber. Horizon is the night mode for the
 * parent phone: true black with red-shifted text, so glancing at it at 3 a.m. doesn't ruin night vision.
 */
@Immutable
data class BmColors(
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val fg: Color,
    val muted: Color,
    val accent: Color,
    val accentInk: Color,
    val alert: Color,
    val ok: Color,
    val warn: Color,
    val night: Boolean,
)

val Moonlight = BmColors(
    bg = Color(0xFF14152E),
    surface = Color(0xFF1F2142),
    surface2 = Color(0xFF2B2D58),
    fg = Color(0xFFF2EDE4),
    muted = Color(0xFFA6A3C2),
    accent = Color(0xFFF4B968),
    accentInk = Color(0xFF2A1C05),
    alert = Color(0xFFFF8F7A),
    ok = Color(0xFF8FD9B4),
    warn = Color(0xFFF0C674),
    night = false,
)

val Horizon = BmColors(
    bg = Color(0xFF000000),
    surface = Color(0xFF110B09),
    surface2 = Color(0xFF1E130F),
    fg = Color(0xFFFFB59A),
    muted = Color(0xFFC4826C),
    accent = Color(0xFFFF7A52),
    accentInk = Color(0xFF1A0800),
    alert = Color(0xFFFF4B3E),
    ok = Color(0xFF6B9E68),
    warn = Color(0xFFE0904C),
    night = true,
)

/** Whether Horizon night colours should be active for [app] at [nowMs]. */
fun isNightTheme(app: AppState, nowMs: Long): Boolean {
    if (app.parent == null) return false
    if (nowMs < app.settings.nightOverrideUntil) return app.settings.nightOverride
    return when (app.settings.nightMode) {
        "on" -> true
        "off" -> false
        else -> isNightHour(nowMs)
    }
}

val LocalBm = staticCompositionLocalOf { Moonlight }

object Bm {
    val c: BmColors @Composable get() = LocalBm.current
}

@Composable
fun BmTheme(colors: BmColors, content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = colors.accent,
        onPrimary = colors.accentInk,
        secondary = colors.ok,
        background = colors.bg,
        onBackground = colors.fg,
        surface = colors.surface,
        onSurface = colors.fg,
        surfaceVariant = colors.surface2,
        onSurfaceVariant = colors.muted,
        surfaceContainer = colors.surface,
        surfaceContainerHigh = colors.surface2,
        surfaceContainerHighest = colors.surface2,
        error = colors.alert,
        outline = colors.muted,
        outlineVariant = colors.surface2,
    )
    val base = Typography()
    val type = Typography(
        displayMedium = base.displayMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
        bodyLarge = base.bodyLarge.copy(lineHeight = 23.sp),
        bodyMedium = base.bodyMedium.copy(lineHeight = 20.sp),
    )
    val shapes = Shapes(
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(26.dp),
        extraLarge = RoundedCornerShape(32.dp),
    )
    CompositionLocalProvider(LocalBm provides colors) {
        MaterialTheme(colorScheme = scheme, typography = type, shapes = shapes, content = content)
    }
}
