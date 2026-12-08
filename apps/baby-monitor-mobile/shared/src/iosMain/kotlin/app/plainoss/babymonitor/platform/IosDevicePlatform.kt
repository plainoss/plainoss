@file:OptIn(ExperimentalForeignApi::class)

package app.plainoss.babymonitor.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import platform.Foundation.NSDate
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.timeIntervalSince1970
import platform.Network.nw_path_get_status
import platform.Network.nw_path_monitor_cancel
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_status_satisfied
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIApplicationWillTerminateNotification
import platform.UIKit.UIDevice
import platform.UIKit.UIDeviceBatteryLevelDidChangeNotification
import platform.UIKit.UIDeviceBatteryState
import platform.UIKit.UIDeviceBatteryStateDidChangeNotification
import platform.UIKit.UIScreen
import platform.darwin.dispatch_get_main_queue
import platform.darwin.NSObjectProtocol
import platform.posix.CLOCK_MONOTONIC_RAW
import platform.posix.clock_gettime_nsec_np

/**
 * iOS [DevicePlatform]: battery from UIDevice battery monitoring, network reachability from NWPathMonitor,
 * screen control through UIApplication / UIScreen. Lives in Kotlin because the engines consume StateFlows.
 * Haptics come from Swift (Core Haptics), passed in as [vibrator].
 *
 * Create it on the main thread; all methods must be called from the main thread (the engines run on
 * Dispatchers.Main).
 */
class IosDevicePlatform(private val vibrator: (LongArray) -> Unit) : DevicePlatform {
    private val device = UIDevice.currentDevice
    private val _battery = MutableStateFlow(Battery(-1, false))
    private val _online = MutableStateFlow(true)
    private val _networkChanges = MutableStateFlow(0L)
    private val observers = mutableListOf<NSObjectProtocol>()
    private val pathMonitor = nw_path_monitor_create()
    /** What the user had before this app first changed the brightness; restored whenever the app isn't in front. */
    private var savedBrightness: Double? = null
    /** The brightness this app wants while in front (null = the user's own). */
    private var wantedBrightness: Double? = null
    private var active = true

    override val battery: StateFlow<Battery> = _battery.asStateFlow()
    override val online: StateFlow<Boolean> = _online.asStateFlow()
    override val networkChanges: StateFlow<Long> = _networkChanges.asStateFlow()

    /**
     * Since iOS 16 `UIDevice.name` is the generic model name ("iPhone") unless the app has the user-assigned
     * device name entitlement, which is exactly what we'd show anyway; fall back to the model if it is empty.
     */
    override val deviceName: String = device.name.trim().ifEmpty { device.model.ifEmpty { "iPhone" } }

    init {
        device.batteryMonitoringEnabled = true
        val center = NSNotificationCenter.defaultCenter
        listOf(UIDeviceBatteryLevelDidChangeNotification, UIDeviceBatteryStateDidChangeNotification).forEach { name ->
            observers += center.addObserverForName(name, null, NSOperationQueue.mainQueue) { _ -> readBattery() }
        }
        readBattery()

        // iOS brightness is system-wide and outlives the app: give the user theirs back whenever the app leaves the
        // front (home, app switcher, lock, closing it) and take ours again when it returns.
        observers += center.addObserverForName(UIApplicationWillResignActiveNotification, null, NSOperationQueue.mainQueue) { _ ->
            active = false
            restoreUserBrightness()
        }
        observers += center.addObserverForName(UIApplicationWillTerminateNotification, null, NSOperationQueue.mainQueue) { _ ->
            active = false
            restoreUserBrightness()
        }
        observers += center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue) { _ ->
            active = true
            applyBrightness()
        }

        // Called with every new path (another interface, lost, back): sockets on the old one may be dead.
        nw_path_monitor_set_update_handler(pathMonitor) { path ->
            _online.value = nw_path_get_status(path) == nw_path_status_satisfied
            _networkChanges.update { it + 1 }
        }
        nw_path_monitor_set_queue(pathMonitor, dispatch_get_main_queue())
        nw_path_monitor_start(pathMonitor)
    }

    private fun readBattery() {
        val level = device.batteryLevel // -1 when unknown (the simulator)
        val state = device.batteryState
        val charging = state == UIDeviceBatteryState.UIDeviceBatteryStateCharging ||
            state == UIDeviceBatteryState.UIDeviceBatteryStateFull
        _battery.value = Battery(if (level < 0f) -1 else (level * 100f + 0.5f).toInt().coerceIn(0, 100), charging)
    }

    override fun keepScreenOn(on: Boolean) {
        UIApplication.sharedApplication.idleTimerDisabled = on
    }

    /** 0–1 sets the screen brightness (0 = the minimum); null restores what the user had before we first changed it. */
    override fun setScreenBrightness(level: Float?) {
        wantedBrightness = level?.toDouble()?.coerceIn(0.0, 1.0)
        if (wantedBrightness == null) restoreUserBrightness() else if (active) applyBrightness()
    }

    private fun applyBrightness() {
        val level = wantedBrightness ?: return
        val screen = UIScreen.mainScreen
        if (savedBrightness == null) savedBrightness = screen.brightness
        screen.brightness = level
    }

    private fun restoreUserBrightness() {
        savedBrightness?.let { UIScreen.mainScreen.brightness = it }
        savedBrightness = null
    }

    override fun vibrate(pattern: LongArray) = vibrator(pattern)

    override fun nowMs(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

    /** Counts deep sleep too, matching Android's `SystemClock.elapsedRealtime()`. */
    override fun elapsedMs(): Long = (clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW.toUInt()) / 1_000_000uL).toLong()

    /** Stops observing (tests); the app keeps one instance for its lifetime. */
    fun dispose() {
        observers.forEach { NSNotificationCenter.defaultCenter.removeObserver(it) }
        observers.clear()
        nw_path_monitor_cancel(pathMonitor)
    }
}
