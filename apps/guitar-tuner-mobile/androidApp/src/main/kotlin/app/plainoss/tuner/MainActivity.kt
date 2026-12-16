package app.plainoss.tuner

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import app.plainoss.tuner.state.MicAccess
import app.plainoss.tuner.state.ThemeChoice
import app.plainoss.tuner.state.TunerRoute
import app.plainoss.tuner.state.TunerUiAction
import app.plainoss.tuner.ui.TunerApp

class MainActivity : ComponentActivity() {
    private val viewModel: TunerViewModel by viewModels()
    private var mic by mutableStateOf(MicAccess.CanAsk)
    private val prefs by lazy { getSharedPreferences("mic", MODE_PRIVATE) }

    /** One request at a time: a second launch would be answered "denied" at once by Android. */
    private var requestInFlight = false
    private var autoAsked = false
    private var rationaleBefore = false

    private val requestMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        requestInFlight = false
        val rationaleNow = shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        mic = when {
            granted -> MicAccess.Granted.also { prefs.edit { putBoolean(DENIED_BEFORE, false) } }
            rationaleNow -> MicAccess.CanAsk.also { prefs.edit { putBoolean(DENIED_BEFORE, true) } }
            // Denied with no rationale after one was shown, or after an earlier refusal: Android
            // will not ask again, only settings can. A dismissed first dialog can still ask.
            rationaleBefore || prefs.getBoolean(DENIED_BEFORE, false) -> MicAccess.Blocked
            else -> MicAccess.CanAsk
        }
    }

    private fun askMic() {
        if (requestInFlight) return
        requestInFlight = true
        autoAsked = true
        rationaleBefore = shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        requestMic.launch(Manifest.permission.RECORD_AUDIO)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(AUTO_ASKED, autoAsked)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        autoAsked = savedInstanceState?.getBoolean(AUTO_ASKED) == true
        enableEdgeToEdge()
        val store = viewModel.store
        setContent {
            val state by store.state.collectAsStateWithLifecycle()
            val settings = state.settings
            val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
            val foreground = lifecycle.isAtLeast(Lifecycle.State.STARTED)

            // Permission can change in system settings while the app is in the background.
            LaunchedEffect(foreground) { if (foreground) refreshMic() }
            // Returning users with an expired one-time grant are asked once per launch.
            LaunchedEffect(state.loaded, settings.onboarded, mic) {
                if (state.loaded && settings.onboarded && mic == MicAccess.CanAsk && !autoAsked) askMic()
            }
            val dark = when (settings.theme) {
                ThemeChoice.System -> isSystemInDarkTheme()
                ThemeChoice.Light -> false
                ThemeChoice.Dark, ThemeChoice.Black -> true
            }
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            LaunchedEffect(settings.keepScreenOn, foreground) {
                if (settings.keepScreenOn && foreground) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            BackHandler(enabled = state.screen != TunerRoute.Tuner) {
                store.dispatch(TunerUiAction.NavigateBack)
            }

            TunerApp(
                store = store,
                mic = mic,
                foreground = foreground,
                onRequestMic = ::askMic,
                onOpenSystemSettings = {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                },
            )
        }
    }

    private fun refreshMic() {
        if (requestInFlight) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        mic = when {
            granted -> MicAccess.Granted
            !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) &&
                prefs.getBoolean(DENIED_BEFORE, false) -> MicAccess.Blocked
            else -> MicAccess.CanAsk
        }
    }

    private companion object {
        const val DENIED_BEFORE = "deniedBefore"
        const val AUTO_ASKED = "autoAsked"
    }
}
