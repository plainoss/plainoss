package app.plainoss.babymonitor.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import androidx.compose.ui.window.ComposeUIViewController
import app.plainoss.babymonitor.platform.Platform
import app.plainoss.babymonitor.session.AppController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import platform.UIKit.UIView
import platform.UIKit.UIViewController

/** Implemented in Swift: the native views the shared UI embeds. */
interface IosViewFactory {
    /** A view showing the remote video for [handle] (the Swift peer's video handle). */
    fun makeVideoView(handle: Any?): UIView
    /** Updates a view made by [makeVideoView] when the handle changes. */
    fun updateVideoView(view: UIView, handle: Any?)
    /** A camera preview that calls [onCode] with each QR code's text. */
    fun makeScannerView(onCode: (String) -> Unit): UIView
    fun disposeScannerView(view: UIView)
}

/** Created once by the iOS app. */
class IosApp(platform: Platform, private val views: IosViewFactory, serverUrl: String) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /**
     * Nothing resumes at launch: iOS never restarts the app by itself, so a launch is always the user's.
     * In "Alerts only", IosSessionHost's SilentKeepAlive holds the background audio session without streaming a
     * muted WebRTC call all night.
     */
    val controller = AppController(scope, platform, serverUrl, keepCallInBackground = false, strings = LocalizedAlertStrings())

    fun viewController(): UIViewController = ComposeUIViewController { BabyMonitorApp(controller, IosPlatformViews(views)) }

    fun setInBackground(background: Boolean) = controller.setInBackground(background)

    /** A https://babymonitor.plainoss.app/p#bm1:… link the app was opened with. */
    fun openUrl(url: String) = controller.offerPairingLink(url)

    private val noticeStrings = LocalizedNoticeStrings()

    /** The alert notification's button titles in the app's language: "I'm going", "Pause alerts 5 min". */
    val goingActionTitle: String get() = noticeStrings.actionGoing
    val pauseActionTitle: String get() = noticeStrings.actionPause

    /** A button on an alert notification was tapped (possibly from the lock screen): "going" or "pause". */
    fun onNotificationAction(action: String) {
        val parent = controller.state.value.parent ?: return
        when (action) {
            "going" -> parent.acknowledgeAlert()
            "pause" -> parent.snooze()
        }
    }
}

private class IosPlatformViews(private val factory: IosViewFactory) : PlatformViews {
    @Composable
    override fun VideoView(handle: Any?, modifier: Modifier) {
        UIKitView(
            factory = { factory.makeVideoView(handle) },
            update = { factory.updateVideoView(it, handle) },
            modifier = modifier,
        )
    }

    @Composable
    override fun QrScanner(onResult: (String) -> Unit, modifier: Modifier) {
        UIKitView(
            factory = { factory.makeScannerView(onResult) },
            onRelease = { factory.disposeScannerView(it) },
            modifier = modifier,
        )
    }
}
