package app.plainoss.foundation

import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIApplicationWillTerminateNotification
import platform.UIKit.UIScreen
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIWindowScene
import platform.darwin.NSObjectProtocol

/**
 * Manages system screen brightness on iOS while preserving the user's original level.
 *
 * iOS screen brightness is system-wide and outlives the app: this manager saves the user's
 * brightness before overriding it and restores it on `UIApplicationWillResignActiveNotification`,
 * `UIApplicationWillTerminateNotification`, and [dispose], re-applying any requested brightness
 * when `UIApplicationDidBecomeActiveNotification` fires.
 */
class IosBrightnessManager(
    initialActive: Boolean =
        UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive,
) {
    private var savedBrightness: Double? = null
    private var wantedBrightness: Double? = null
    private var active: Boolean = initialActive
    private val observers = mutableListOf<NSObjectProtocol>()

    init {
        val center = NSNotificationCenter.defaultCenter
        observers += center.addObserverForName(
            UIApplicationWillResignActiveNotification,
            null,
            NSOperationQueue.mainQueue,
        ) { _ ->
            active = false
            restore()
        }
        observers += center.addObserverForName(
            UIApplicationWillTerminateNotification,
            null,
            NSOperationQueue.mainQueue,
        ) { _ ->
            active = false
            restore()
        }
        observers += center.addObserverForName(
            UIApplicationDidBecomeActiveNotification,
            null,
            NSOperationQueue.mainQueue,
        ) { _ ->
            active = true
            apply()
        }
    }

    /**
     * Sets the desired screen brightness in `0f..1f` (`0f` = minimum), or `null` to restore the
     * user's brightness.
     */
    fun setBrightness(level: Float?) {
        wantedBrightness = level?.toDouble()?.coerceIn(0.0, 1.0)
        if (wantedBrightness == null) {
            restore()
        } else if (active) {
            apply()
        }
    }

    private fun activeScreen(): UIScreen? {
        var fallback: UIScreen? = null
        for (scene in UIApplication.sharedApplication.connectedScenes) {
            val windowScene = scene as? UIWindowScene ?: continue
            if (fallback == null) fallback = windowScene.screen
            if (windowScene.activationState == UISceneActivationStateForegroundActive) {
                return windowScene.screen
            }
        }
        return fallback
    }

    private fun apply() {
        val level = wantedBrightness ?: return
        val screen = activeScreen() ?: return
        if (savedBrightness == null) savedBrightness = screen.brightness
        screen.brightness = level
    }

    private fun restore() {
        val previous = savedBrightness ?: return
        activeScreen()?.brightness = previous
        savedBrightness = null
    }

    /** Restores the user's brightness (if overridden) and removes lifecycle observers. */
    fun dispose() {
        restore()
        val center = NSNotificationCenter.defaultCenter
        observers.forEach(center::removeObserver)
        observers.clear()
    }
}
