package app.plainoss.speedometer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIApplicationWillTerminateNotification
import platform.UIKit.UIBackgroundTaskInvalid
import platform.UIKit.UIScreen
import platform.UIKit.UIStatusBarAnimation
import platform.UIKit.UIStatusBarStyle
import platform.UIKit.UIStatusBarStyleLightContent
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.UIViewController
import platform.UIKit.addChildViewController
import platform.UIKit.didMoveToParentViewController
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * The whole app for the iOS host: the live screen and its routes, with the HUD as a
 * full-screen mode instead of Android's separate activity. GPS runs while the app is in the
 * foreground; Float, picture-in-picture and the background service are Android only.
 */
@OptIn(ExperimentalForeignApi::class)
fun MainViewController(): UIViewController {
    val host = SpeedometerHostController()
    host.content = ComposeUIViewController {
        SpeedometerRoot(onHudChanged = { host.hudMode = it })
    }
    return host
}

/**
 * Entry point for the Swift host when it provides the root controller (needed for
 * `prefersHomeIndicatorAutoHidden`, which is an Objective-C category method not overridable in Kotlin).
 */
fun MainViewController(onHudChanged: (Boolean) -> Unit): UIViewController =
    ComposeUIViewController { SpeedometerRoot(onHudChanged = onHudChanged) }

@Composable
private fun SpeedometerRoot(onHudChanged: (Boolean) -> Unit) {
    val app = IosSpeedometer
    val session = app.session
    val viewModel = remember { SpeedViewModel(session, app.tripStore, app.floatShowing) }
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    var hud by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(hud) { onHudChanged(hud) }

    // Measures while the app is in the foreground; leaving it checkpoints the trip.
    LifecycleStartEffect(session) {
        session.hold(app)
        onStopOrDispose {
            session.release(app)
            flushInBackground(app)
        }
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
        app.locationFeed.onServicesEnabledChanged = { session.refreshLocation() }
        onDispose {
            app.locationFeed.onAuthorizationChanged = null
            app.locationFeed.onServicesEnabledChanged = null
        }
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

/**
 * Full brightness while the HUD shows with [boost] on; the user's level comes back after.
 * iOS brightness is system-wide and outlives the app: give the user theirs back whenever the
 * app leaves the front (home, app switcher, lock, closing it) and take ours again when it returns.
 */
@Composable
private fun HudBrightness(boost: Boolean) {
    DisposableEffect(boost) {
        val screen = UIScreen.mainScreen
        var savedBrightness: Double? = null
        var active = UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive

        fun applyBrightness() {
            if (!boost || !active) return
            if (savedBrightness == null) savedBrightness = screen.brightness
            screen.brightness = 1.0
        }

        fun restoreBrightness() {
            savedBrightness?.let { screen.brightness = it }
            savedBrightness = null
        }

        applyBrightness()

        val center = NSNotificationCenter.defaultCenter
        val observers = listOf(
            center.addObserverForName(UIApplicationWillResignActiveNotification, null, NSOperationQueue.mainQueue) { _ ->
                active = false
                restoreBrightness()
            },
            center.addObserverForName(UIApplicationWillTerminateNotification, null, NSOperationQueue.mainQueue) { _ ->
                active = false
                restoreBrightness()
            },
            center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue) { _ ->
                active = true
                applyBrightness()
            },
        )

        onDispose {
            observers.forEach { center.removeObserver(it) }
            restoreBrightness()
        }
    }
}

private fun flushInBackground(app: IosSpeedometer) {
    val uiApp = UIApplication.sharedApplication
    var taskId = UIBackgroundTaskInvalid
    fun endTask() {
        val id = taskId
        if (id != UIBackgroundTaskInvalid) {
            taskId = UIBackgroundTaskInvalid
            uiApp.endBackgroundTask(id)
        }
    }
    taskId = uiApp.beginBackgroundTaskWithExpirationHandler {
        dispatch_async(dispatch_get_main_queue()) { endTask() }
    }
    app.flush { endTask() }
}

/**
 * Root view controller around the Compose content so the app controls the dark appearance,
 * light status bar icons, and HUD immersive mode (hidden status bar and auto-hidden home indicator).
 */
@OptIn(ExperimentalForeignApi::class)
private class SpeedometerHostController : UIViewController(nibName = null, bundle = null) {
    internal var content: UIViewController? = null

    var hudMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            setNeedsStatusBarAppearanceUpdate()
        }

    override fun viewDidLoad() {
        super.viewDidLoad()
        overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleDark
        val child = content ?: return
        addChildViewController(child)
        child.view.setFrame(view.bounds)
        child.view.autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
        view.addSubview(child.view)
        child.didMoveToParentViewController(this)
    }

    override fun preferredStatusBarStyle(): UIStatusBarStyle = UIStatusBarStyleLightContent

    override fun prefersStatusBarHidden(): Boolean = hudMode

    override fun preferredStatusBarUpdateAnimation(): UIStatusBarAnimation =
        UIStatusBarAnimation.UIStatusBarAnimationFade
}

private fun openAppSettings() {
    val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
    UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any>(), completionHandler = null)
}
