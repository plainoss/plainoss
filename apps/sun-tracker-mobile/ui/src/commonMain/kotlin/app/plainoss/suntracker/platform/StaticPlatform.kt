package app.plainoss.suntracker.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import app.plainoss.suntracker.sky.CameraPose
import app.plainoss.suntracker.ui.ar.CameraAccess
import app.plainoss.suntracker.ui.ar.CameraFrame
import app.plainoss.suntracker.ui.ar.PoseSource

/**
 * A platform without a map, camera or working sensors, for previews and UI tests. Tests pass
 * their own [camera] and [poses] to steer the AR tab.
 */
@Stable
internal class StaticPlatform(
    override val camera: CameraPlatform = StaticCamera(),
    private val poses: PoseSource = StaticPoses(),
) : SunPlatform {
    override val appName = "Sun Tracker"
    override val versionName = "preview"
    override val map: MapPlatform? = null

    @Composable
    override fun rememberPoseSource(latitude: Double, longitude: Double): PoseSource = poses

    @Composable
    override fun reducedMotion(): Boolean = false

    @Composable
    override fun StatusBarIcons(darkBehind: Boolean) = Unit

    @Composable
    override fun KeepScreenOn() = Unit

    @Composable
    override fun displayRotationDegrees(): Int = 0
}

/** A camera that is never granted unless [permitted]; asking reports [answer]. */
internal class StaticCamera(
    private val initial: CameraAccess = CameraAccess.NoCamera,
    private val permitted: Boolean = false,
    private val answer: CameraAccess = CameraAccess.Declined,
) : CameraPlatform {
    var settingsOpened = 0
        private set

    override fun initialAccess(): CameraAccess = initial

    override fun hasPermission(): Boolean = permitted

    @Composable
    override fun rememberPermissionRequest(onResult: (CameraAccess) -> Unit): () -> Unit = { onResult(answer) }

    override fun openAppSettings() {
        settingsOpened++
    }

    @Composable
    override fun Preview(onFrame: (CameraFrame) -> Unit, onUnavailable: () -> Unit, modifier: Modifier) = Unit
}

/** A phone without orientation sensors, or held still at [pose]. */
internal class StaticPoses(override val pose: CameraPose? = null, override val available: Boolean = pose != null) : PoseSource {
    override val compassUnreliable = false
    override val headingOffset = 0.0
    override fun applyHeadingOffset(degrees: Double) = Unit
}
