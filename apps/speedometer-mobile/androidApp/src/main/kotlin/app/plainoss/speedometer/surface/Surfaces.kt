package app.plainoss.speedometer.surface

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import app.plainoss.speedometer.SpeedometerApp
import app.plainoss.speedometer.hud.ActivityHudLauncher
import app.plainoss.speedometer.overlay.OverlayFloatHost
import app.plainoss.speedometer.pip.ActivityPipHost
import app.plainoss.speedometer.service.TripService
import kotlinx.coroutines.flow.StateFlow

/**
 * The speed surfaces beyond the main screen. Each is a seam: [create] picks the
 * implementations, and the rest of the app only talks to these interfaces.
 */
class Surfaces(val float: FloatHost, val pip: PipHost, val hud: HudLauncher) {
    companion object {
        /** The app's surfaces. Swap an implementation here; nothing else needs to change. */
        fun create(app: SpeedometerApp): Surfaces {
            val pip = ActivityPipHost(app)
            return Surfaces(float = OverlayFloatHost(app, pip), pip = pip, hud = ActivityHudLauncher)
        }
    }
}

/**
 * Float: the speed widget over other apps. The widget lives in [TripService] (a location
 * foreground service that is also a LifecycleOwner and SavedStateRegistryOwner, so a
 * ComposeView in a WindowManager overlay can use it as its view-tree owners).
 */
interface FloatHost {
    /** True while the widget is on screen. Keeps [TripService] running and switches its notification to "Float is running". */
    val showing: StateFlow<Boolean>

    /**
     * The main screen's Float button, called on the visible [activity]. Decides between
     * starting Float ([TripService.startFloat]), asking for the overlay permission (see
     * [Prompt]) and falling back to picture-in-picture.
     */
    fun launch(activity: ComponentActivity)

    /** Called by [TripService] (in the foreground, main thread) after [TripService.startFloat]: show the widget. */
    fun attach(service: TripService)

    /** Remove the widget. Called on Stop and when the service ends; must be safe to call when not shown. */
    fun detach()

    /** In-app UI drawn over the live screen, e.g. the overlay-permission explainer. Empty when idle. */
    @Composable
    fun Prompt()
}

/** Picture-in-picture: Float's fallback when the overlay permission is refused or unavailable. */
interface PipHost {
    fun isSupported(context: Context): Boolean

    /** Enters picture-in-picture now; false when the device or activity cannot. */
    fun enter(activity: ComponentActivity): Boolean

    /** MainActivity.onUserLeaveHint, for entering on Home before Android 12. */
    fun onUserLeaveHint(activity: ComponentActivity)
}

/** HUD: the mirrored windshield screen (its own activity). */
interface HudLauncher {
    /** False hides the HUD button. */
    val available: Boolean

    /** The HUD button, called on the visible [activity]. */
    fun launch(activity: ComponentActivity)
}
