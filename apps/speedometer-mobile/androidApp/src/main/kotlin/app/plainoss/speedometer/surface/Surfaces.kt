package app.plainoss.speedometer.surface

import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.PackageManager
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import app.plainoss.speedometer.SpeedometerApp
import app.plainoss.speedometer.service.TripService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The speed surfaces beyond the main screen. Each is a seam: [create] picks the
 * implementations, and the rest of the app only talks to these interfaces.
 */
class Surfaces(val float: FloatHost, val pip: PipHost, val hud: HudLauncher) {
    companion object {
        /** The app's surfaces. Swap an implementation here; nothing else needs to change. */
        fun create(@Suppress("UNUSED_PARAMETER") app: SpeedometerApp): Surfaces {
            val pip = ActivityPipHost()
            return Surfaces(float = PipFallbackFloatHost(pip), pip = pip, hud = NoHud)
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

/** Square picture-in-picture of the main activity; the content is ui/pip/PipContent. */
class ActivityPipHost : PipHost {
    override fun isSupported(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    override fun enter(activity: ComponentActivity): Boolean {
        if (!isSupported(activity)) return false
        val params = PictureInPictureParams.Builder().setAspectRatio(Rational(1, 1)).build()
        return try {
            activity.enterPictureInPictureMode(params)
        } catch (_: IllegalStateException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    override fun onUserLeaveHint(activity: ComponentActivity) = Unit
}

/** Until the overlay widget exists, Float shows the speed in picture-in-picture. */
class PipFallbackFloatHost(private val pip: PipHost) : FloatHost {
    private val _showing = MutableStateFlow(false)
    override val showing: StateFlow<Boolean> = _showing.asStateFlow()

    override fun launch(activity: ComponentActivity) {
        pip.enter(activity)
    }

    override fun attach(service: TripService) = Unit

    override fun detach() = Unit

    @Composable
    override fun Prompt() = Unit
}

/** No HUD on this build: the HUD button is hidden. */
object NoHud : HudLauncher {
    override val available: Boolean = false

    override fun launch(activity: ComponentActivity) = Unit
}
