package app.plainoss.babymonitor

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.plainoss.babymonitor.ui.AndroidPlatformViews
import app.plainoss.babymonitor.ui.BabyMonitorApp
import app.plainoss.babymonitor.ui.BmTheme
import app.plainoss.babymonitor.ui.Moonlight
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as MonitorApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        // Light status-bar icons on the app's night background.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        app.permissions.attach(this)
        if (savedInstanceState == null) handleIntent(intent)

        setContent {
            Box {
                BabyMonitorApp(app.controller, AndroidPlatformViews)
                BmTheme(Moonlight) { StopConfirmation() }
            }
        }

        // Nothing starts by itself here: the app opens on the mode screen, which says so if the last session ended
        // without a Stop. (Only the service's own restart by the system continues a session, see MonitorService.)

        // During an alert the app may show over the lock screen and turn the screen on (the full-screen intent).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                app.notifier.alertActive.collect(::showOverLockScreen)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> intent.dataString?.let { link ->
                if (intent.data?.host == PAIRING_HOST) app.offerPairingLink(link)
            }
            ACTION_CONFIRM_STOP -> app.requestStop(true)
            ACTION_ALERT -> showOverLockScreen(true)
        }
    }

    private var shownOverLockScreen = false

    private fun showOverLockScreen(show: Boolean) {
        if (show == shownOverLockScreen) return
        shownOverLockScreen = show
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(show)
            setTurnScreenOn(show)
        } else {
            @Suppress("DEPRECATION")
            val flags = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            if (show) window.addFlags(flags) else window.clearFlags(flags)
        }
    }

    /**
     * A notification's Stop: asked here first, since a stray tap on the lock screen mustn't end the night's monitoring.
     * A parent phone then stops like its in-app Stop: at once, with the offer to stop the baby phone too (or undo).
     */
    @Composable
    private fun StopConfirmation() {
        val requested by app.stopRequested.collectAsStateWithLifecycle()
        val state by app.controller.state.collectAsStateWithLifecycle()
        if (!requested) return
        if (state.nursery == null && state.parent == null) {
            // Nothing to stop any more (stopped in the app meanwhile).
            LaunchedEffect(Unit) { app.requestStop(false) }
            return
        }
        AlertDialog(
            onDismissRequest = { app.requestStop(false) },
            title = { Text(stringResource(R.string.stop_confirm_title)) },
            text = { Text(stringResource(if (state.parent != null) R.string.stop_confirm_text_parent else R.string.stop_confirm_text)) },
            confirmButton = {
                TextButton(onClick = {
                    app.requestStop(false)
                    app.controller.stopSession()
                }) { Text(stringResource(R.string.stop_confirm_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { app.requestStop(false) }) { Text(stringResource(R.string.stop_confirm_no)) }
            },
        )
    }

    companion object {
        const val ACTION_ALERT = "app.plainoss.babymonitor.action.ALERT"
        const val ACTION_CONFIRM_STOP = "app.plainoss.babymonitor.action.CONFIRM_STOP"
        const val PAIRING_HOST = "babymonitor.plainoss.app"
    }
}
