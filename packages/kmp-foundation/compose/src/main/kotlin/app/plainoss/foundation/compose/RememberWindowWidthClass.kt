package app.plainoss.foundation.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import app.plainoss.foundation.WindowWidthClass
import app.plainoss.foundation.windowWidthClassFor

/**
 * Computes the Material 3 [WindowWidthClass] for the current window width in `dp`.
 *
 * Uses `LocalWindowInfo.current.containerSize` when available so multi-window, split-screen,
 * and foldable size changes trigger recomposition, falling back to
 * `LocalConfiguration.current.screenWidthDp` when `containerSize` is unmeasured (`<= 0`).
 */
@Composable
fun rememberWindowWidthClass(): WindowWidthClass {
    val containerWidthPx = LocalWindowInfo.current.containerSize.width
    val widthDp = if (containerWidthPx > 0) {
        with(LocalDensity.current) { containerWidthPx.toDp().value }
    } else {
        LocalConfiguration.current.screenWidthDp.toFloat()
    }
    return windowWidthClassFor(widthDp)
}
