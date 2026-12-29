package app.plainoss.speedometer.hud

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.plainoss.speedometer.platform.AndroidSpeedPlatform
import app.plainoss.speedometer.platform.LocalSpeedPlatform
import app.plainoss.speedometer.session.holdWhileStarted
import app.plainoss.speedometer.speedometerApp
import app.plainoss.speedometer.surface.HudLauncher
import app.plainoss.speedometer.ui.hud.HudScreen
import app.plainoss.speedometer.ui.theme.SpeedTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * HUD: the phone lies under the windshield and the glass reflects the mirrored speed.
 * Pure black, full brightness (HUD brightness boost), immersive, screen kept on. Measures
 * while visible like the main screen. Back or Exit returns to the app.
 */
class HudActivity : ComponentActivity() {
    private val app get() = speedometerApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        holdWhileStarted(app.session)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        immersive()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.session.app.map { it.hudBoost }.distinctUntilChanged().collect(::setBoost)
            }
        }

        setContent {
            val state by app.session.state.collectAsStateWithLifecycle()
            val settings by app.session.app.collectAsStateWithLifecycle()
            val ready by app.session.ready.collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalSpeedPlatform provides AndroidSpeedPlatform) {
                SpeedTheme(trueBlack = true) {
                    HudScreen(
                        state = state,
                        boost = settings.hudBoost,
                        showHint = ready && !settings.hudHintSeen,
                        onHintShown = { app.session.updateApp { it.copy(hudHintSeen = true) } },
                        onExit = ::finish,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onStop() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Bars revealed by a swipe hide again once focus returns.
        if (hasFocus) immersive()
    }

    private fun immersive() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun setBoost(on: Boolean) {
        window.attributes = window.attributes.apply {
            screenBrightness = if (on) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }
}

/** Opens [HudActivity] from the live screen. */
object ActivityHudLauncher : HudLauncher {
    override val available: Boolean = true

    override fun launch(activity: ComponentActivity) {
        try {
            activity.startActivity(Intent(activity, HudActivity::class.java))
        } catch (_: ActivityNotFoundException) {
            // Declared in the manifest; cannot be missing.
        }
    }
}
