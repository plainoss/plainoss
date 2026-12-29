package app.plainoss.suntracker.platform

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import app.plainoss.suntracker.BuildConfig
import app.plainoss.suntracker.R
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.ui.ar.CameraAccess
import app.plainoss.suntracker.ui.ar.CameraFrame
import app.plainoss.suntracker.ui.ar.PoseSource
import app.plainoss.suntracker.ui.map.MapController
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability

/** The shared interface's view of Android, for one activity. */
@Stable
class AndroidSunPlatform(private val activity: ComponentActivity) : SunPlatform {
    override val appName: String = activity.getString(R.string.app_name)
    override val versionName: String = BuildConfig.VERSION_NAME
    override val map: MapPlatform? = if (GoogleMaps.isAvailable(activity)) GoogleMapPlatform else null
    override val camera: CameraPlatform = AndroidCamera(activity)

    @Composable
    override fun rememberPoseSource(latitude: Double, longitude: Double): PoseSource = rememberOrientationSensor(latitude, longitude)

    /** True when animations are off (developer options or accessibility "Remove animations"). */
    @Composable
    override fun reducedMotion(): Boolean = remember {
        Settings.Global.getFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }

    @Composable
    override fun StatusBarIcons(darkBehind: Boolean) {
        val view = LocalView.current
        if (view.isInEditMode) return
        SideEffect {
            WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars = !darkBehind
        }
    }

    @Composable
    override fun KeepScreenOn() {
        val view = LocalView.current
        DisposableEffect(view) {
            val previous = view.keepScreenOn
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = previous }
        }
    }

    /** Refreshed via [DisplayManager.DisplayListener] so 180-degree flips also update rotation. */
    @Composable
    override fun displayRotationDegrees(): Int {
        val view = LocalView.current
        val context = LocalContext.current
        var rotation by remember(view) { mutableIntStateOf((view.display?.rotation ?: 0) * 90) }
        DisposableEffect(view, context) {
            val displayManager = context.getSystemService(DisplayManager::class.java)
            val listener = object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(displayId: Int) = Unit
                override fun onDisplayRemoved(displayId: Int) = Unit
                override fun onDisplayChanged(displayId: Int) {
                    val viewDisplay = view.display ?: return
                    if (viewDisplay.displayId == displayId) {
                        rotation = viewDisplay.rotation * 90
                    }
                }
            }
            displayManager?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
            rotation = (view.display?.rotation ?: 0) * 90
            onDispose { displayManager?.unregisterDisplayListener(listener) }
        }
        return rotation
    }
}

/** Whether this phone can show the map. */
object GoogleMaps {
    @Volatile private var cached: Boolean? = null

    /**
     * True when this build has a Maps API key and the phone has Google Play services. Without
     * them the Map tab shows the sun data without a base map. Decided once per process.
     */
    fun isAvailable(context: Context): Boolean = cached ?: run {
        val playServices = runCatching {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
        }.getOrDefault(false)
        (BuildConfig.MAPS_API_KEY.isNotBlank() && playServices).also { cached = it }
    }
}

private object GoogleMapPlatform : MapPlatform {
    @Composable
    override fun rememberController(): MapController = remember { GoogleMapController() }

    @Composable
    override fun MapView(controller: MapController, style: MapStyle, onLongPress: (GeoPoint) -> Unit, modifier: Modifier) {
        GoogleMapView(controller as GoogleMapController, style, onLongPress, modifier)
    }
}

/** The back camera through CameraX, with the runtime permission flow. */
private class AndroidCamera(private val activity: ComponentActivity) : CameraPlatform {
    override fun initialAccess(): CameraAccess = when {
        !activity.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) -> CameraAccess.NoCamera
        hasPermission() -> CameraAccess.Granted
        else -> CameraAccess.NeedsExplanation
    }

    override fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    @Composable
    override fun rememberPermissionRequest(onResult: (CameraAccess) -> Unit): () -> Unit {
        val currentOnResult by rememberUpdatedState(onResult)
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            // After a denial Android still shows the dialog only if it would show a rationale.
            val canAskAgain = ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
            currentOnResult(
                when {
                    granted -> CameraAccess.Granted
                    canAskAgain -> CameraAccess.Declined
                    else -> CameraAccess.Blocked
                },
            )
        }
        return remember(launcher) { { launcher.launch(Manifest.permission.CAMERA) } }
    }

    override fun openAppSettings() {
        // A device without a settings screen for apps throws; the drawn sky keeps working.
        runCatching {
            activity.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    @Composable
    override fun Preview(onFrame: (CameraFrame) -> Unit, onUnavailable: () -> Unit, modifier: Modifier) {
        CameraPreview(onFrame, onUnavailable, modifier)
    }
}
