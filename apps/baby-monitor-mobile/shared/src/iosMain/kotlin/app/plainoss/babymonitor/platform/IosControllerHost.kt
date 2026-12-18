package app.plainoss.babymonitor.platform

import app.plainoss.babymonitor.session.AlertStrings
import app.plainoss.babymonitor.session.AppController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * iOS entry point into `:shared`: owns the main-thread [CoroutineScope] and [AppController],
 * and exposes lock-screen notification action routing and deep-link / push hooks to Swift.
 */
class IosControllerHost(
    platform: Platform,
    serverUrl: String,
    strings: AlertStrings = AlertStrings(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /**
     * Nothing resumes at launch: iOS never restarts the app by itself, so a launch is always the user's.
     * In "Alerts only", background alerts are delivered by APNs rather than a silent audio stream;
     * in "Hear everything", WebRTC live audio keeps the session running.
     */
    val controller: AppController = AppController(
        scope = scope,
        platform = platform,
        serverUrl = serverUrl,
        keepCallInBackground = false,
        strings = strings,
    )

    fun setInBackground(background: Boolean) = controller.setInBackground(background)

    /** A `https://babymonitor.plainoss.app/p#bm1:…` link the app was opened with. */
    fun openUrl(url: String) = controller.offerPairingLink(url)

    fun setPushToken(token: String?, sandbox: Boolean) = controller.setPushToken(token, sandbox)

    /** A button on an alert notification was tapped (possibly from the lock screen): `"going"` or `"pause"`. */
    fun onNotificationAction(action: String) {
        val parent = controller.state.value.parent ?: return
        when (action) {
            "going" -> parent.acknowledgeAlert()
            "pause" -> parent.snooze()
        }
    }

    fun dispose() {
        scope.cancel()
    }
}
