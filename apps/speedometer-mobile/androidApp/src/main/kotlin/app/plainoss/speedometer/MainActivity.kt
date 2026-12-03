package app.plainoss.speedometer

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.plainoss.speedometer.location.LocationAccess
import app.plainoss.speedometer.location.LocationPermissions
import app.plainoss.speedometer.platform.AndroidSpeedPlatform
import app.plainoss.speedometer.platform.LocalSpeedPlatform
import app.plainoss.speedometer.service.TripService
import app.plainoss.speedometer.session.holdWhileStarted
import app.plainoss.speedometer.state.TripStatus
import app.plainoss.speedometer.ui.AppCallbacks
import app.plainoss.speedometer.ui.SpeedApp
import app.plainoss.speedometer.ui.pip.PipContent
import app.plainoss.speedometer.ui.theme.SpeedTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The live screen. Shows speed at once (no splash), asks for location in place, keeps GPS
 * on while started (also in picture-in-picture), and starts [TripService] when a trip runs
 * so it keeps recording after the user leaves. Rotation follows the system setting.
 */
class MainActivity : ComponentActivity() {
    private val app get() = speedometerApp
    private val viewModel: SpeedViewModel by viewModels {
        viewModelFactory { initializer { SpeedViewModel(app.session, app.tripStore, app.surfaces.float.showing) } }
    }
    private var inPip by mutableStateOf(false)

    private val locationRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        viewModel.onLocationPermissionResult()
    }

    /** Asked once, just before the first background service starts; the service starts either way. */
    private val notificationRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        startTripServiceIfNeeded()
    }

    private val pipListener = Consumer<PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        holdWhileStarted(app.session)
        inPip = isInPictureInPictureMode
        addOnPictureInPictureModeChangedListener(pipListener)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.session.state
                    .map { it.trip.status != TripStatus.Idle }
                    .distinctUntilChanged()
                    .filter { it }
                    .collect { onTripRunning() }
            }
        }

        val callbacks = AppCallbacks(
            onFloat = { app.surfaces.float.launch(this) },
            onHud = { app.surfaces.hud.launch(this) },
            onRequestLocation = { locationRequest.launch(LocationPermissions.REQUEST) },
            onOpenAppSettings = { open(LocationPermissions.appSettingsIntent(this)) },
            onOpenLocationSettings = { open(LocationPermissions.locationSettingsIntent()) },
        )
        setContent {
            val ui by viewModel.ui.collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalSpeedPlatform provides AndroidSpeedPlatform) {
                SpeedTheme(trueBlack = ui.app.trueBlack) {
                    if (inPip) {
                        PipContent(ui.speed)
                    } else {
                        SpeedApp(
                            ui = ui,
                            actions = viewModel,
                            callbacks = callbacks,
                            hudAvailable = app.surfaces.hud.available,
                            overlay = { app.surfaces.float.Prompt() },
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Permission or the location switch may have changed in system settings.
        app.session.refreshLocation()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
    }

    override fun onDestroy() {
        removeOnPictureInPictureModeChangedListener(pipListener)
        super.onDestroy()
    }

    /** A trip started while visible: keep recording in the background via the service. */
    private fun onTripRunning() {
        val needsAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !LocationPermissions.canPostNotifications(this) &&
            !app.session.app.value.notificationsAsked
        if (needsAsk) {
            viewModel.onNotificationsAsked()
            notificationRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startTripServiceIfNeeded()
        }
    }

    private fun startTripServiceIfNeeded() {
        val running = app.session.state.value.trip.status != TripStatus.Idle
        if (!running || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        if (LocationPermissions.access(this) != LocationAccess.Precise) return
        TripService.start(this)
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // Some trimmed-down builds lack the settings screen; nothing else to offer.
        }
    }
}
