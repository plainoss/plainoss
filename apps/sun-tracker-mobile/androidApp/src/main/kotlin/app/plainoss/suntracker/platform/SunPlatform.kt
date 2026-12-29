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
 * What the shared interface needs from the operating system. The Android app implements it with
 * Google Maps, CameraX and the sensor framework; the iOS one (`IosSunPlatform`) with MapKit,
 * AVFoundation and Core Motion. Provided through [LocalSunPlatform].
 */
@Stable
interface SunPlatform {
    /** App name and version for the About footer. */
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
    /** Starting state when the AR tab opens: no camera, already allowed, or not asked yet. */
    fun initialAccess(): CameraAccess

    fun hasPermission(): Boolean

    /** Returns a function that asks for camera access and reports the outcome to [onResult]. */
    @Composable
    fun rememberPermissionRequest(onResult: (CameraAccess) -> Unit): () -> Unit

    /** Opens this app's page in the system settings, where a blocked permission can be granted. */
    fun openAppSettings()

    /** The live preview, filling [modifier]; only shown once access is granted. */
    @Composable
    fun Preview(onFrame: (CameraFrame) -> Unit, onUnavailable: () -> Unit, modifier: Modifier)
}

val LocalSunPlatform = staticCompositionLocalOf<SunPlatform> { error("No SunPlatform provided") }

/** False on exiting tabs inside [AnimatedContent] so they do not overwrite the incoming tab's status bar. */
val LocalApplyStatusBar = staticCompositionLocalOf { true }
