package app.plainoss.speedometer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plainoss.speedometer.IosSpeedometer
import app.plainoss.speedometer.SpeedViewModel
import app.plainoss.speedometer.platform.IosSpeedPlatform
import app.plainoss.speedometer.platform.LocalSpeedPlatform
import app.plainoss.speedometer.ui.hud.HudScreen
import app.plainoss.speedometer.ui.theme.SpeedTheme
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIScreen
import platform.UIKit.UIViewController

/**
 * The whole app for the iOS host: the live screen and its routes, with the HUD as a
 * full-screen mode instead of Android's separate activity. GPS runs while the app is in the
 * foreground; Float, picture-in-picture and the background service are Android only.
 */
fun MainViewController(): UIViewController = ComposeUIViewController { SpeedometerRoot() }

@Composable
private fun SpeedometerRoot() {
    val app = IosSpeedometer
    val session = app.session
    val viewModel = remember { SpeedViewModel(session, app.tripStore, app.floatShowing) }
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    var hud by rememberSaveable { mutableStateOf(false) }

    // Measures while the app is in the foreground; leaving it checkpoints the trip.
    LifecycleStartEffect(session) {
        session.hold(app)
        onStopOrDispose { session.release(app) }
    }
    // Permission may have changed in the Settings app.
    LifecycleResumeEffect(session) {
        session.refreshLocation()
        onPauseOrDispose { }
    }
    DisposableEffect(app.locationFeed) {
        app.locationFeed.onAuthorizationChanged = { afterRequest ->
            if (afterRequest) viewModel.onLocationPermissionResult() else session.refreshLocation()
        }
        onDispose { app.locationFeed.onAuthorizationChanged = null }
    }

    val callbacks = remember {
        AppCallbacks(
            onFloat = null,
            onHud = { hud = true },
            onRequestLocation = {
                // iOS asks only once; after that only the Settings app can grant it.
                if (app.locationFeed.canAsk) app.locationFeed.requestPermission() else openAppSettings()
            },
            onOpenAppSettings = ::openAppSettings,
            // iOS apps cannot open the Location Services switch itself; their own page is closest.
            onOpenLocationSettings = ::openAppSettings,
        )
    }

    CompositionLocalProvider(LocalSpeedPlatform provides IosSpeedPlatform) {
        if (hud) {
            SpeedTheme(trueBlack = true) {
                HudBrightness(ui.app.hudBoost)
                IosSpeedPlatform.KeepScreenOn(true)
                HudScreen(
                    state = ui.speed,
                    boost = ui.app.hudBoost,
                    showHint = ui.ready && !ui.app.hudHintSeen,
                    onHintShown = { session.updateApp { it.copy(hudHintSeen = true) } },
                    onExit = { hud = false },
                )
            }
        } else {
            SpeedTheme(trueBlack = ui.app.trueBlack) {
                SpeedApp(ui = ui, actions = viewModel, callbacks = callbacks, hudAvailable = true)
            }
        }
    }
}

/** Full brightness while the HUD shows with [boost] on; the user's level comes back after. */
@Composable
private fun HudBrightness(boost: Boolean) {
    DisposableEffect(boost) {
        val screen = UIScreen.mainScreen
        val before = screen.brightness
        if (boost) screen.brightness = 1.0
        onDispose { if (boost) screen.brightness = before }
    }
}

private fun openAppSettings() {
    val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
    UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any>(), completionHandler = null)
}
