package app.plainoss.speedometer.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import platform.Foundation.NSBundle
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIApplication

/** iOS's [SpeedPlatform]: the idle timer and Reduce Motion. There is no Float on iOS. */
@Stable
object IosSpeedPlatform : SpeedPlatform {
    override val versionName: String =
        NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "?"

    override val floatSettings: (@Composable () -> Unit)? = null

    @Composable
    override fun reducedMotion(): Boolean = remember { UIAccessibilityIsReduceMotionEnabled() }

    @Composable
    override fun KeepScreenOn(enabled: Boolean) {
        DisposableEffect(enabled) {
            UIApplication.sharedApplication.idleTimerDisabled = enabled
            onDispose { UIApplication.sharedApplication.idleTimerDisabled = false }
        }
    }
}
