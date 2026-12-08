package app.plainoss.arruler.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.ComposeUIViewController
import app.plainoss.arruler.UiText
import app.plainoss.arruler.ar.ArFrame
import app.plainoss.arruler.ar.ArKitBridge
import app.plainoss.arruler.ar.ArKitSession
import app.plainoss.arruler.platform.IosMeasurementStore
import app.plainoss.arruler.platform.IosRulerPlatform
import app.plainoss.arruler.platform.LocalRulerPlatform
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle
import platform.UIKit.UIViewController

/**
 * The whole app for the iOS host. The host passes its Swift [ArKitBridge]; everything else
 * (measurement logic, storage, photos, sharing, permissions) is Kotlin in this module.
 */
fun MainViewController(bridge: ArKitBridge): UIViewController {
    val session = ArKitSession(bridge)
    var controller: UIViewController? = null
    val platform = IosRulerPlatform(session, IosMeasurementStore()) { controller }
    return ComposeUIViewController { IosRulerApp(platform, session) }.also { controller = it }
}

/** The iOS counterpart of Android's MainActivity: camera lifecycle around [RulerApp]. */
@Composable
private fun IosRulerApp(platform: IosRulerPlatform, session: ArKitSession) {
    var frame by remember { mutableStateOf(ArFrame()) }
    var cameraGranted by remember { mutableStateOf(IosRulerPlatform.cameraAuthorized) }
    var cameraError by remember { mutableStateOf<UiText?>(null) }
    var practice by remember { mutableStateOf(false) }
    var active by remember {
        mutableStateOf(UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive)
    }
    fun startCamera(retry: Boolean = false) {
        if (cameraGranted && !practice && active && (cameraError == null || retry)) {
            cameraError = null
            session.resume()
        }
    }
    DisposableEffect(session) {
        val haptics = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleLight)
        session.onFrame = { frame = it }
        session.onError = { cameraError = it }
        session.onPointAdded = { haptics.impactOccurred() }
        val notifications = NSNotificationCenter.defaultCenter
        val observers = listOf(
            notifications.addObserverForName(UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue) { _ ->
                active = true
                UIApplication.sharedApplication.idleTimerDisabled = true
                // Access may have changed in Settings while the app was in the background.
                val previouslyGranted = cameraGranted
                cameraGranted = IosRulerPlatform.cameraAuthorized
                startCamera(retry = cameraGranted && !previouslyGranted)
            },
            notifications.addObserverForName(UIApplicationWillResignActiveNotification, null, NSOperationQueue.mainQueue) { _ ->
                active = false
                UIApplication.sharedApplication.idleTimerDisabled = false
                session.pause()
            },
        )
        if (active) UIApplication.sharedApplication.idleTimerDisabled = true
        startCamera()
        onDispose {
            UIApplication.sharedApplication.idleTimerDisabled = false
            observers.forEach(notifications::removeObserver)
            session.pause()
            session.onFrame = null
            session.onError = null
            session.onPointAdded = null
        }
    }
    CompositionLocalProvider(LocalRulerPlatform provides platform) {
        RulerApp(
            frame = frame,
            cameraGranted = cameraGranted,
            cameraError = cameraError,
            practiceEnabled = practice,
            onPermissionResult = { granted ->
                cameraGranted = granted
                if (granted) startCamera(retry = true)
            },
            onPracticeChange = { enabled ->
                val developerPractice = platform.developerTools && enabled
                if (developerPractice != practice) {
                    session.clear()
                    frame = ArFrame()
                    practice = developerPractice
                    if (developerPractice) session.pause() else startCamera(retry = true)
                }
            },
            onRetryCamera = { startCamera(retry = true) },
        )
    }
}
