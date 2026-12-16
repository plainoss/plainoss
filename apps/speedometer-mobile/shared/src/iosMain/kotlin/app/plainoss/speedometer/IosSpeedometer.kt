package app.plainoss.speedometer

import app.plainoss.foundation.IosBrightnessManager
import app.plainoss.speedometer.core.defaultSpeedUnit
import app.plainoss.speedometer.data.SETTINGS_FILE_NAME
import app.plainoss.speedometer.data.SettingsStore
import app.plainoss.speedometer.data.TripCheckpointStore
import app.plainoss.speedometer.data.TripStore
import app.plainoss.speedometer.platform.IosAlertSink
import app.plainoss.speedometer.platform.IosLocationFeed
import app.plainoss.speedometer.platform.epochMs
import app.plainoss.speedometer.platform.uptimeMs
import app.plainoss.speedometer.session.SpeedSession
import app.plainoss.speedometer.state.SpeedController
import app.plainoss.speedometer.state.SpeedUiAction
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSLocale
import platform.Foundation.NSLocaleCountryCode
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask
import platform.Foundation.currentLocale
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * The iOS process's one session, stores, and [SpeedController], mirroring Android's SpeedometerApp.
 * Files live in `<Application Support>/Speedometer/` (excluded from iCloud backup): the settings
 * DataStore, `trips/`, and `checkpoint/`, in the same formats as on Android.
 */
object IosSpeedometer {
    private val scope = MainScope()
    private var regionCodeOverride: String? = null

    private val dir: String by lazy { appDirectory() }

    val locationFeed: IosLocationFeed by lazy { IosLocationFeed() }

    val tripStore: TripStore by lazy { TripStore("$dir/trips") }

    val brightnessManager: IosBrightnessManager by lazy { IosBrightnessManager() }

    val session: SpeedSession by lazy {
        SpeedSession(
            scope = scope,
            settingsStore = SettingsStore("$dir/datastore/$SETTINGS_FILE_NAME") {
                val region = regionCodeOverride
                    ?: (NSLocale.currentLocale.objectForKey(NSLocaleCountryCode) as? String)
                defaultSpeedUnit(region)
            },
            tripStore = tripStore,
            checkpoints = TripCheckpointStore("$dir/checkpoint"),
            feed = locationFeed,
            alerts = IosAlertSink(),
            elapsedClock = ::uptimeMs,
            wallClock = ::epochMs,
        )
    }

    /** iOS has no Float. */
    val floatShowing = MutableStateFlow(false)

    val store: SpeedController by lazy {
        locationFeed.onAuthorizationChanged = { afterRequest ->
            if (afterRequest) {
                store.dispatch(SpeedUiAction.OnLocationPermissionResult)
            } else {
                store.dispatch(SpeedUiAction.RefreshLocation)
            }
        }
        locationFeed.onServicesEnabledChanged = {
            store.dispatch(SpeedUiAction.RefreshLocation)
        }
        SpeedController(
            session = session,
            trips = tripStore,
            floatShowing = floatShowing,
            scope = scope,
        )
    }

    /** Sets the ISO region code (from Swift `Locale.current.region?.identifier`) before `store` initializes. */
    fun configureRegion(regionCode: String?) {
        regionCodeOverride = regionCode
    }

    fun startSession() {
        session.hold(this)
    }

    fun stopSessionAndFlushInBackground() {
        session.release(this)
        flushInBackground()
    }

    /** Flushes pending session writes on the app scope and runs [onDone] on the main thread when complete. */
    fun flush(onDone: () -> Unit) {
        scope.launch {
            try {
                session.flush()
            } finally {
                onDone()
            }
        }
    }

    fun flushInBackground() {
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
        flush { endTask() }
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun appDirectory(): String {
        val files = NSFileManager.defaultManager
        val base = files.URLForDirectory(NSApplicationSupportDirectory, NSUserDomainMask, null, true, null)
            ?: error("No Application Support directory")
        val url = base.URLByAppendingPathComponent("Speedometer", isDirectory = true) ?: base
        files.createDirectoryAtURL(url, withIntermediateDirectories = true, attributes = null, error = null)
        // Like Android's backup rules: trips and settings stay on this device.
        url.setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
        return requireNotNull((url as NSURL).path) { "No path for $url" }
    }
}
