package app.plainoss.babymonitor.ui

import androidx.compose.runtime.Composable
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled

@Composable
actual fun reducedMotion(): Boolean = UIAccessibilityIsReduceMotionEnabled()
