package app.plainoss.tuner.ui

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

/** Material 3 adaptive window width breakpoints (`< 600 dp`, `600..839 dp`, `>= 840 dp`). */
internal enum class WindowWidthClass {
    Compact,
    Medium,
    Expanded,
}

@Composable
internal fun rememberWindowWidthClass(): WindowWidthClass {
    val containerWidthPx = LocalWindowInfo.current.containerSize.width
    val widthDp = if (containerWidthPx > 0) {
        with(LocalDensity.current) { containerWidthPx.toDp().value }
    } else {
        LocalConfiguration.current.screenWidthDp.toFloat()
    }
    return when {
        widthDp.isNaN() || widthDp < 600f -> WindowWidthClass.Compact
        widthDp < 840f -> WindowWidthClass.Medium
        else -> WindowWidthClass.Expanded
    }
}

private fun isReducedMotionEnabled(context: Context): Boolean {
    val resolver = runCatching { context.contentResolver }.getOrNull() ?: return false
    return runCatching {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)
}

private fun observeReducedMotion(context: Context): Flow<Boolean> = callbackFlow {
    val appContext = runCatching { context.applicationContext }.getOrNull() ?: context
    trySend(isReducedMotionEnabled(appContext))

    val resolver = runCatching { appContext.contentResolver }.getOrNull()
    val uri = runCatching {
        Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
    }.getOrNull()

    if (resolver == null || uri == null) {
        awaitClose {}
        return@callbackFlow
    }

    val handler = runCatching { Looper.getMainLooper()?.let(::Handler) }.getOrNull()
    val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            trySend(isReducedMotionEnabled(appContext))
        }
    }

    val registered = runCatching {
        resolver.registerContentObserver(uri, false, observer)
    }.isSuccess

    awaitClose {
        if (registered) {
            try {
                resolver.unregisterContentObserver(observer)
            } catch (_: RuntimeException) {
            }
        }
    }
}.distinctUntilChanged()

@Composable
internal fun rememberReducedMotion(): Boolean {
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
