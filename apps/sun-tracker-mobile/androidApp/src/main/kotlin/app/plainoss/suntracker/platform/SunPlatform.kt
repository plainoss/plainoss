package app.plainoss.suntracker.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.ui.ar.CameraAccess
import app.plainoss.suntracker.ui.ar.CameraFrame
import app.plainoss.suntracker.ui.ar.PoseSource
import app.plainoss.suntracker.ui.map.MapController

/**
 * What the Android Compose interface needs from the platform.
 */
@Stable
interface SunPlatform {
    val appName: String
    val versionName: String

    /** The base map, or null when this device or build cannot show one; the Map tab then shows the sun data on a plain background. */
    val map: MapPlatform?

    val camera: CameraPlatform

    /** Where the phone points, for the AR tab; sensors run only while the screen is resumed. */
    @Composable
    fun rememberPoseSource(latitude: Double, longitude: Double): PoseSource

    /** True when the user turned animations off in the system settings. */
    @Composable
    fun reducedMotion(): Boolean

    /** Sets the status bar icons for the content behind them: light icons when [darkBehind]. */
    @Composable
    fun StatusBarIcons(darkBehind: Boolean)

    /** Keeps the display awake while this is in the composition. */
    @Composable
    fun KeepScreenOn()

    /** How far the display is turned from the device's natural orientation, in degrees: 0, 90, 180 or 270. */
    @Composable
    fun displayRotationDegrees(): Int
}

/** A live base map under the sun overlay. */
@Stable
interface MapPlatform {
    @Composable
    fun rememberController(): MapController

    /** The map itself, following [style] and reporting long presses. */
    @Composable
    fun MapView(controller: MapController, style: MapStyle, onLongPress: (GeoPoint) -> Unit, modifier: Modifier)
}

/** The back camera for the AR tab. */
@Stable
interface CameraPlatform {
    fun initialAccess(): CameraAccess

    fun hasPermission(): Boolean

    @Composable
    fun rememberPermissionRequest(onResult: (CameraAccess) -> Unit): () -> Unit

    fun openAppSettings()

    @Composable
    fun Preview(onFrame: (CameraFrame) -> Unit, onUnavailable: () -> Unit, modifier: Modifier)
}

val LocalSunPlatform = staticCompositionLocalOf<SunPlatform> { error("No SunPlatform provided") }
