package app.plainoss.babymonitor.ui

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun reducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    // "Remove animations" in the accessibility settings sets the animator scale to 0.
    return remember(resolver) { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}
