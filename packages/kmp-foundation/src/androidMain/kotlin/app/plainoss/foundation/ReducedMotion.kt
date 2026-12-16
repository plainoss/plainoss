package app.plainoss.foundation

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Returns `true` when Android's "Remove animations" accessibility setting is enabled
 * (`Settings.Global.ANIMATOR_DURATION_SCALE == 0f`), safely returning `false` if the resolver
 * is unavailable or throws in tests.
 */
fun isReducedMotionEnabled(context: Context): Boolean {
    val resolver = runCatching { context.contentResolver }.getOrNull() ?: return false
    return runCatching {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)
}

/**
 * Observes `Settings.Global.ANIMATOR_DURATION_SCALE` reactively and emits whenever reduced-motion
 * status changes.
 */
fun observeReducedMotion(context: Context): Flow<Boolean> = callbackFlow {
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
            } catch (_: Throwable) {
                // Ignore teardown races if the resolver was already disposed in tests.
            }
        }
    }
}.distinctUntilChanged()
