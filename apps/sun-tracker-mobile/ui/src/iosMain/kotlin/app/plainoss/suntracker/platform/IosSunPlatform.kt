package app.plainoss.suntracker.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.LocalWindowInfo
import app.plainoss.suntracker.ui.ar.PoseSource
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSBundle
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIApplication
import platform.UIKit.UIInterfaceOrientationLandscapeLeft
import platform.UIKit.UIInterfaceOrientationLandscapeRight
import platform.UIKit.UIInterfaceOrientationPortraitUpsideDown
import platform.UIKit.UIStatusBarStyleDarkContent
import platform.UIKit.UIStatusBarStyleLightContent
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.UIViewController
import platform.UIKit.UIWindowScene
import platform.UIKit.addChildViewController
import platform.UIKit.didMoveToParentViewController

/** The shared interface's view of iOS: MapKit, AVFoundation and Core Motion. */
@Stable
class IosSunPlatform internal constructor(private val host: SunHostController) : SunPlatform {
    override val appName: String = bundleString("CFBundleDisplayName") ?: bundleString("CFBundleName") ?: "Sun Tracker"
    override val versionName: String = bundleString("CFBundleShortVersionString") ?: ""
    override val map: MapPlatform = MapKitPlatform
    override val camera: CameraPlatform = IosCamera()

    @Composable
    override fun rememberPoseSource(latitude: Double, longitude: Double): PoseSource =
        rememberMotionPoseSource(displayRotationDegrees())

    @Composable
    override fun reducedMotion(): Boolean = remember { UIAccessibilityIsReduceMotionEnabled() }

    @Composable
    override fun StatusBarIcons(darkBehind: Boolean) {
        SideEffect { host.lightStatusBar = darkBehind }
    }

    @Composable
    override fun KeepScreenOn() {
        DisposableEffect(Unit) {
            UIApplication.sharedApplication.idleTimerDisabled = true
            onDispose { UIApplication.sharedApplication.idleTimerDisabled = false }
        }
    }

    /** Android's display rotation for the current interface orientation; read again when the window changes shape. */
    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    override fun displayRotationDegrees(): Int {
        val size = LocalWindowInfo.current.containerSize
        return remember(size) {
            val scene = UIApplication.sharedApplication.connectedScenes.firstOrNull { it is UIWindowScene } as? UIWindowScene
            when (scene?.interfaceOrientation) {
                // Home indicator on the right: the device is turned counter-clockwise, Android's ROTATION_90.
                UIInterfaceOrientationLandscapeRight -> 90
                UIInterfaceOrientationPortraitUpsideDown -> 180
                UIInterfaceOrientationLandscapeLeft -> 270
                else -> 0
            }
        }
    }

    private fun bundleString(key: String): String? = NSBundle.mainBundle.objectForInfoDictionaryKey(key) as? String
}

/**
 * Root view controller around the Compose content, so the app can choose the status bar icon
 * colour (Compose's own controller does not expose it).
 */
@OptIn(ExperimentalForeignApi::class)
class SunHostController internal constructor() : UIViewController(nibName = null, bundle = null) {
    internal var content: UIViewController? = null

    var lightStatusBar: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            setNeedsStatusBarAppearanceUpdate()
        }

    override fun viewDidLoad() {
        super.viewDidLoad()
        val child = content ?: return
        addChildViewController(child)
        child.view.setFrame(view.bounds)
        child.view.autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
        view.addSubview(child.view)
        child.didMoveToParentViewController(this)
    }

    override fun preferredStatusBarStyle() = if (lightStatusBar) UIStatusBarStyleLightContent else UIStatusBarStyleDarkContent
}
