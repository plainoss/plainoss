package app.plainoss.speedometer.overlay

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import app.plainoss.speedometer.SpeedometerApp
import app.plainoss.speedometer.location.LocationAccess
import app.plainoss.speedometer.location.LocationPermissions
import app.plainoss.speedometer.service.TripService
import app.plainoss.speedometer.surface.FloatHost
import app.plainoss.speedometer.surface.PipHost
import app.plainoss.speedometer.ui.float.OverlayExplainer
import java.lang.ref.WeakReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Float as a WindowManager overlay hosted by [TripService].
 *
 * - [launch]: with "Display over other apps" granted, starts the service and sends the app
 *   to the background so the user lands where they were, now with Float on top. Without
 *   it, [Prompt] explains the permission first; "Not now" falls back to picture-in-picture.
 *   After the user switches it on in settings the app comes back and Float starts.
 * - While any of the app's own screens is visible, the widget steps aside (the app shows
 *   the speed already) and returns when the app goes to the background.
 * - Revoking the permission while Float runs removes it; the service then stops itself
 *   unless a trip records. After process death nothing restarts: the service is not sticky.
 */
class OverlayFloatHost(private val app: SpeedometerApp, private val pip: PipHost) : FloatHost {
    private val _showing = MutableStateFlow(false)
    override val showing: StateFlow<Boolean> = _showing.asStateFlow()

    private var window: FloatWindow? = null
    private var revokeWatch: AutoCloseable? = null
    private var grantWatch: AutoCloseable? = null

    /** The activity showing the explainer, and whether we sent the user to the settings page. */
    private var explaining by mutableStateOf(false)
    private var explainerActivity: WeakReference<ComponentActivity>? = null
    private var awaitingGrant = false

    /** Our activities that are started and not in picture-in-picture. */
    private var visibleActivities = 0

    init {
        app.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    visibleActivities++
                    window?.setHidden(true)
                }

                override fun onActivityStopped(activity: Activity) {
                    visibleActivities = (visibleActivities - 1).coerceAtLeast(0)
                    if (visibleActivities == 0) window?.setHidden(false)
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }

    override fun launch(activity: ComponentActivity) {
        if (LocationPermissions.access(activity) != LocationAccess.Precise) return
        if (OverlayPermission.canDraw(activity)) {
            start(activity)
        } else {
            explain(activity)
        }
    }

    private fun start(activity: ComponentActivity) {
        dismissExplainer()
        try {
            TripService.startFloat(activity)
        } catch (_: IllegalStateException) {
            // Not allowed from the background; the button is only on the visible screen.
            return
        } catch (_: SecurityException) {
            return
        }
        // Let the app slip away so the user lands on their previous app with Float on top.
        activity.moveTaskToBack(true)
    }

    private fun explain(activity: ComponentActivity) {
        explainerActivity = WeakReference(activity)
        explaining = true
        app.session.updateApp { it.copy(floatExplainerSeen = true) }
        activity.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onResume(owner: LifecycleOwner) {
                    if (awaitingGrant) checkGrant()
                }

                override fun onDestroy(owner: LifecycleOwner) {
                    owner.lifecycle.removeObserver(this)
                    if (explainerActivity?.get() === activity) {
                        stopGrantWatch()
                        explainerActivity = null
                    }
                }
            },
        )
    }

    /** "Open setting": the system page; we watch the switch and come back when it flips on. */
    private fun openSetting() {
        val activity = explainerActivity?.get() ?: return
        try {
            activity.startActivity(OverlayPermission.settingsIntent(activity))
        } catch (_: ActivityNotFoundException) {
            // Some trimmed-down builds have no such page: picture-in-picture is all we can offer.
            usePip()
            return
        }
        awaitingGrant = true
        stopGrantWatch()
        grantWatch = OverlayPermission.watch(app) {
            val current = explainerActivity?.get() ?: return@watch
            if (!awaitingGrant || !OverlayPermission.canDraw(app)) return@watch
            if (current.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                checkGrant()
            } else {
                // Bring the app back from the settings page (allowed now that we may draw over apps).
                try {
                    current.startActivity(
                        Intent(current, current.javaClass).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                    )
                } catch (_: RuntimeException) {
                    // The user returns by themselves; onResume starts Float then.
                }
            }
        }
    }

    private fun checkGrant() {
        val activity = explainerActivity?.get() ?: return
        if (!OverlayPermission.canDraw(activity)) return
        awaitingGrant = false
        stopGrantWatch()
        start(activity)
    }

    private fun usePip() {
        val activity = explainerActivity?.get()
        dismissExplainer()
        if (activity != null) pip.enter(activity)
    }

    private fun dismissExplainer() {
        explaining = false
        awaitingGrant = false
        stopGrantWatch()
    }

    private fun stopGrantWatch() {
        grantWatch?.close()
        grantWatch = null
    }

    override fun attach(service: TripService) {
        val current = window
        if (current != null) {
            current.setHidden(visibleActivities > 0)
            _showing.value = true
            return
        }
        if (!OverlayPermission.canDraw(service)) {
            _showing.value = false
            return
        }
        val created = FloatWindow(service, onCloseRequested = ::detach)
        created.setHidden(visibleActivities > 0)
        if (!created.open()) {
            created.close()
            _showing.value = false
            return
        }
        window = created
        _showing.value = true
        revokeWatch?.close()
        revokeWatch = OverlayPermission.watch(service.applicationContext) {
            if (window != null && !OverlayPermission.canDraw(app)) detach()
        }
    }

    override fun detach() {
        revokeWatch?.close()
        revokeWatch = null
        val current = window ?: run {
            _showing.value = false
            return
        }
        window = null
        current.close()
        _showing.value = false
    }

    @Composable
    override fun Prompt() {
        OverlayExplainer(
            visible = explaining,
            pipAvailable = explainerActivity?.get()?.let(pip::isSupported) ?: false,
            onOpenSetting = ::openSetting,
            onPip = ::usePip,
            onDismiss = ::dismissExplainer,
        )
    }
}
