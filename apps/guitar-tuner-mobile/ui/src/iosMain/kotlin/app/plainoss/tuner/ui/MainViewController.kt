package app.plainoss.tuner.ui

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.window.ComposeUIViewController
import app.plainoss.tuner.audio.AudioSession
import app.plainoss.tuner.audio.IosAudioInput
import app.plainoss.tuner.audio.IosTonePlayer
import app.plainoss.tuner.data.IosSettingsStore
import app.plainoss.tuner.state.ThemeChoice
import app.plainoss.tuner.state.TunerController
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.MainScope
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * The whole app for the iOS host (iosApp/), which only puts this controller in its window.
 * The microphone ([IosAudioInput]), tones ([IosTonePlayer]) and settings ([IosSettingsStore],
 * in Application Support) are all implemented here in Kotlin.
 */
fun MainViewController(): UIViewController {
    val tones = IosTonePlayer()
    // Lives as long as the app; the process ends with the window.
    val controller = TunerController(
        audio = IosAudioInput(),
        tones = tones,
        store = IosSettingsStore(settingsPath()),
        scope = MainScope(),
    )
    return ComposeUIViewController { IosTunerHost(controller) }
}

@androidx.compose.runtime.Composable
private fun IosTunerHost(controller: TunerController) {
    val settings by controller.settings.collectAsState()
    val loaded by controller.loaded.collectAsState()
    var mic by remember { mutableStateOf(currentMic()) }
    var foreground by remember { mutableStateOf(UIApplication.sharedApplication.applicationState != UIApplicationState.UIApplicationStateBackground) }
    var requestInFlight by remember { mutableStateOf(false) }
    var autoAsked by remember { mutableStateOf(false) }
    val nav = rememberTunerNav()
    val viewController = LocalUIViewController.current

    val askMic: () -> Unit = {
        if (!requestInFlight) {
            requestInFlight = true
            autoAsked = true
            AudioSession.requestPermission {
                dispatch_async(dispatch_get_main_queue()) {
                    requestInFlight = false
                    mic = currentMic()
                }
            }
        }
    }

    // Listening stops in the background (like Android's STARTED); the permission can change in Settings.
    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        val observers = listOf(
            center.addObserverForName(UIApplicationWillEnterForegroundNotification, null, NSOperationQueue.mainQueue) { _ -> foreground = true },
            center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) { _ ->
                foreground = false
                controller.stopListening()
                AudioSession.deactivate()
            },
            center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue) { _ ->
                if (!requestInFlight) mic = currentMic()
            },
        )
        onDispose {
            UIApplication.sharedApplication.idleTimerDisabled = false
            observers.forEach(center::removeObserver)
        }
    }
    // Returning users who never answered the prompt are asked once per launch, as on Android.
    LaunchedEffect(loaded, settings.onboarded, mic) {
        if (loaded && settings.onboarded && mic == MicAccess.CanAsk && !autoAsked) askMic()
    }
    LaunchedEffect(settings.keepScreenOn, foreground) {
        UIApplication.sharedApplication.idleTimerDisabled = settings.keepScreenOn && foreground
    }
    // An explicit app theme also sets the status bar's light or dark content.
    LaunchedEffect(settings.theme) {
        viewController.overrideUserInterfaceStyle = when (settings.theme) {
            ThemeChoice.System -> UIUserInterfaceStyle.UIUserInterfaceStyleUnspecified
            ThemeChoice.Light -> UIUserInterfaceStyle.UIUserInterfaceStyleLight
            ThemeChoice.Dark, ThemeChoice.Black -> UIUserInterfaceStyle.UIUserInterfaceStyleDark
        }
        viewController.setNeedsStatusBarAppearanceUpdate()
    }

    TunerApp(
        controller = controller,
        mic = mic,
        foreground = foreground,
        nav = nav,
        onRequestMic = askMic,
        onOpenSystemSettings = {
            NSURL.URLWithString(UIApplicationOpenSettingsURLString)?.let {
                UIApplication.sharedApplication.openURL(it, options = emptyMap<Any?, Any>(), completionHandler = null)
            }
        },
    )
}

/** iOS asks once; after a refusal only the Settings app can grant the microphone. */
private fun currentMic(): MicAccess = when (AudioSession.permission) {
    AudioSession.Permission.Granted -> MicAccess.Granted
    AudioSession.Permission.Denied -> MicAccess.Blocked
    AudioSession.Permission.Undetermined -> MicAccess.CanAsk
}

@OptIn(ExperimentalForeignApi::class)
private fun settingsPath(): String {
    val dir = NSFileManager.defaultManager.URLForDirectory(
        NSApplicationSupportDirectory, NSUserDomainMask, appropriateForURL = null, create = true, error = null,
    )
    return requireNotNull(dir?.URLByAppendingPathComponent("tuner.preferences_pb")?.path) { "No Application Support directory" }
}
