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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import app.plainoss.tuner.state.ThemeChoice
import app.plainoss.tuner.ui.MicAccess
import app.plainoss.tuner.ui.TunerApp
import app.plainoss.tuner.ui.rememberTunerNav

class MainActivity : ComponentActivity() {
    private val viewModel: TunerViewModel by viewModels()
    private var mic by mutableStateOf(MicAccess.CanAsk)

    private val requestMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        mic = when {
            granted -> MicAccess.Granted
            // Refused without the system offering to ask again: only settings can change it.
            !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) -> MicAccess.Blocked
            else -> MicAccess.CanAsk
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val controller = viewModel.controller
        setContent {
            val settings by controller.settings.collectAsStateWithLifecycle()
            val loaded by controller.loaded.collectAsStateWithLifecycle()
            val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
            val foreground = lifecycle.isAtLeast(Lifecycle.State.STARTED)
            val nav = rememberTunerNav()
            var autoAsked by rememberSaveable { mutableStateOf(false) }

            // Permission can change in system settings while the app is in the background.
            LaunchedEffect(foreground) { if (foreground) refreshMic() }
            // Returning users with an expired one-time grant are asked once per launch.
            LaunchedEffect(loaded, settings.onboarded, mic) {
                if (loaded && settings.onboarded && mic == MicAccess.CanAsk && !autoAsked) {
                    autoAsked = true
                    requestMic.launch(Manifest.permission.RECORD_AUDIO)
                }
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
            BackHandler(enabled = nav.canGoBack) { nav.back() }

            TunerApp(
                controller = controller,
                mic = mic,
                foreground = foreground,
                nav = nav,
                onRequestMic = { requestMic.launch(Manifest.permission.RECORD_AUDIO) },
                onOpenSystemSettings = {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                },
            )
        }
    }

    private fun refreshMic() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        mic = when {
            granted -> MicAccess.Granted
            mic == MicAccess.Blocked -> MicAccess.Blocked
            else -> MicAccess.CanAsk
        }
    }
}
