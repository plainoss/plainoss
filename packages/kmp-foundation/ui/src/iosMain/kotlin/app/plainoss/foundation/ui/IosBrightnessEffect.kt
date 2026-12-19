package app.plainoss.foundation.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import app.plainoss.foundation.IosBrightnessManager

/**
 * Applies [level] (`0f..1f`, or `null` for system brightness) on iOS using [IosBrightnessManager],
 * restoring the user's brightness across backgrounding, termination, and disposal.
 */
@Composable
fun IosBrightnessEffect(level: Float?) {
    val manager = remember { IosBrightnessManager() }
    DisposableEffect(manager) {
        onDispose { manager.dispose() }
    }
    DisposableEffect(manager, level) {
        manager.setBrightness(level)
        onDispose { }
    }
}
