package app.plainoss.speedometer.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import platform.Foundation.NSBundle
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled

/** iOS's [SpeedPlatform]: the idle timer and Reduce Motion. There is no Float on iOS. */
@Stable
object IosSpeedPlatform : SpeedPlatform {
    override val versionName: String =
        NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "?"

    override val floatSettings: (@Composable () -> Unit)? = null

    @Composable
    override fun reducedMotion(): Boolean = remember { UIAccessibilityIsReduceMotionEnabled() }

    @Composable
    override fun KeepScreenOn(enabled: Boolean) = app.plainoss.foundation.ui.KeepScreenOn(enabled)
}
