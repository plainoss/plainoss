package app.plainoss.foundation.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plainoss.foundation.isReducedMotionEnabled
import app.plainoss.foundation.observeReducedMotion
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

/**
 * Observes Android's reduced-motion accessibility setting (`ANIMATOR_DURATION_SCALE == 0f`)
 * reactively via `ContentObserver` and refreshes immediately on `Lifecycle.Event.ON_RESUME`.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    val appContext = remember(context) {
        runCatching { context.applicationContext }.getOrNull() ?: context
    }
    val resumeSignals = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        resumeSignals.tryEmit(Unit)
    }

    val flow = remember(appContext, resumeSignals) {
        merge(
            observeReducedMotion(appContext),
            resumeSignals.map { isReducedMotionEnabled(appContext) },
        ).distinctUntilChanged()
    }

    val reducedMotion by flow.collectAsStateWithLifecycle(
        initialValue = remember(appContext) { isReducedMotionEnabled(appContext) },
    )
    return reducedMotion
}
