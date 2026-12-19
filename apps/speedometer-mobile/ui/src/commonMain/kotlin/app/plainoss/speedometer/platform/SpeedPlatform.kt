package app.plainoss.speedometer.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * What the shared interface needs from the operating system beyond the session (location,
 * alerts and storage come in through [app.plainoss.speedometer.session.SpeedSession]). The
 * Android app implements it with window flags and system settings, the iOS app with UIKit.
 * Provided through [LocalSpeedPlatform].
 */
@Stable
interface SpeedPlatform {
    /** App version for About & privacy. */
    val versionName: String

    /**
     * Settings for Float, the speed over other apps (Android's battery help card), or null
     * where Float does not exist; the Settings screen then leaves out the Float section.
     */
    val floatSettings: (@Composable () -> Unit)?

    /** True when the user switched animations off in the system settings. */
    @Composable
    fun reducedMotion(): Boolean

    /** Keeps the display awake while this is in the composition and [enabled]. */
    @Composable
    fun KeepScreenOn(enabled: Boolean)
}

/** A platform without system hooks, for previews and UI tests. */
@Stable
object StaticSpeedPlatform : SpeedPlatform {
    override val versionName = "preview"
    override val floatSettings: (@Composable () -> Unit)? = null

    @Composable
    override fun reducedMotion(): Boolean = false

    @Composable
    override fun KeepScreenOn(enabled: Boolean) = Unit
}

val LocalSpeedPlatform = staticCompositionLocalOf<SpeedPlatform> { StaticSpeedPlatform }
