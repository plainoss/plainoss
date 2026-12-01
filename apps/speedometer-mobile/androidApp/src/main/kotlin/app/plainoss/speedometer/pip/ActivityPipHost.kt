package app.plainoss.speedometer.pip

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.plainoss.speedometer.R
import app.plainoss.speedometer.SpeedometerApp
import app.plainoss.speedometer.state.TripStatus
import app.plainoss.speedometer.surface.PipHost
import java.util.WeakHashMap
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Picture-in-picture of the main activity: Float's fallback when "Display over other apps"
 * is refused. A short, wide window (2:1) with just the digits, unit and limit bar
 * (ui/pip/PipContent). Once the user chose it, leaving the app enters it by itself (auto
 * enter on Android 12+, onUserLeaveHint before) until they close the window. While a trip
 * records, the window offers Pause / Resume.
 */
class ActivityPipHost(private val app: SpeedometerApp) : PipHost {
    /** The user chose picture-in-picture in this process and has not closed it since. */
    private var chosen = false
    private val tracked = WeakHashMap<ComponentActivity, Unit>()
    private var receiverRegistered = false

    override fun isSupported(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    override fun enter(activity: ComponentActivity): Boolean {
        if (!isSupported(activity)) return false
        chosen = true
        track(activity)
        val params = params(activity)
        return try {
            activity.setPictureInPictureParams(params)
            activity.enterPictureInPictureMode(params)
        } catch (_: IllegalStateException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    override fun onUserLeaveHint(activity: ComponentActivity) {
        // Android 12+ enters by itself (setAutoEnterEnabled); older versions need the hint.
        if (chosen && Build.VERSION.SDK_INT < Build.VERSION_CODES.S && !activity.isInPictureInPictureMode) enter(activity)
    }

    private fun params(activity: ComponentActivity): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(ASPECT)
            .setActions(actions(activity))
        sourceRect(activity)?.let { builder.setSourceRectHint(it) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Only after the user picked picture-in-picture; never as a surprise on Home.
            if (chosen) builder.setAutoEnterEnabled(true) else builder.setAutoEnterEnabled(false)
            // Text, not video: a crisp re-layout beats a stretched snapshot while resizing.
            builder.setSeamlessResizeEnabled(false)
        }
        return builder.build()
    }

    /** A 2:1 band through the middle of the screen, where the digits are, for the enter animation. */
    private fun sourceRect(activity: ComponentActivity): Rect? {
        val view = activity.window?.decorView ?: return null
        val visible = Rect()
        if (!view.getGlobalVisibleRect(visible) || visible.isEmpty) return null
        val width = visible.width()
        val height = minOf(visible.height(), width / 2)
        val top = visible.top + (visible.height() - height) * 2 / 5
        return Rect(visible.left, top, visible.left + width, top + height)
    }

    private fun actions(context: Context): List<RemoteAction> {
        val status = app.session.state.value.trip.status
        if (status == TripStatus.Idle) return emptyList()
        val paused = status == TripStatus.Paused
        val title = context.getString(if (paused) R.string.pip_resume_trip else R.string.pip_pause_trip)
        val icon = Icon.createWithResource(context, if (paused) R.drawable.ic_pip_resume else R.drawable.ic_pip_pause)
        val intent = PendingIntent.getBroadcast(
            context,
            REQUEST_TRIP,
            Intent(ACTION_TRIP).setPackage(context.packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return listOf(RemoteAction(icon, title, title, intent))
    }

    private fun refresh(activity: ComponentActivity, force: Boolean = false) {
        if (!force && !chosen && !activity.isInPictureInPictureMode) return
        try {
            activity.setPictureInPictureParams(params(activity))
        } catch (_: IllegalStateException) {
            // Activity is going away.
        } catch (_: IllegalArgumentException) {
            // Shouldn't happen with fixed params.
        }
    }

    /** Watches one activity: PiP dismissal turns auto-enter off; trip changes update the button. */
    private fun track(activity: ComponentActivity) {
        registerReceiver()
        if (tracked.containsKey(activity)) return
        tracked[activity] = Unit
        var wasInPip = activity.isInPictureInPictureMode
        val pipListener = Consumer<PictureInPictureModeChangedInfo> { if (it.isInPictureInPictureMode) wasInPip = true }
        activity.addOnPictureInPictureModeChangedListener(pipListener)
        activity.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onResume(owner: LifecycleOwner) {
                    if (!activity.isInPictureInPictureMode) wasInPip = false
                    refresh(activity)
                }

                override fun onStop(owner: LifecycleOwner) {
                    // Expanding a PiP window resumes the activity; closing it stops it.
                    if (wasInPip && !activity.isChangingConfigurations) {
                        wasInPip = false
                        chosen = false
                        refresh(activity, force = true)
                    }
                }

                override fun onDestroy(owner: LifecycleOwner) {
                    activity.removeOnPictureInPictureModeChangedListener(pipListener)
                    owner.lifecycle.removeObserver(this)
                    tracked.remove(activity)
                }
            },
        )
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.session.state.map { it.trip.status }.distinctUntilChanged().collect { refresh(activity) }
            }
        }
    }

    private fun registerReceiver() {
        if (receiverRegistered) return
        receiverRegistered = true
        ContextCompat.registerReceiver(
            app,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val session = app.session
                    when (session.state.value.trip.status) {
                        TripStatus.Recording -> session.pauseTrip()
                        TripStatus.Paused -> session.resumeTrip()
                        TripStatus.Idle -> Unit
                    }
                }
            },
            IntentFilter(ACTION_TRIP),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    companion object {
        /** Short and wide, so the system window stays small (Android allows up to 2.39:1). */
        val ASPECT = Rational(2, 1)
        private const val ACTION_TRIP = "app.plainoss.speedometer.action.PIP_TRIP"
        private const val REQUEST_TRIP = 3
    }
}
