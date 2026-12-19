package app.plainoss.speedometer

import app.plainoss.speedometer.core.defaultSpeedUnit
import app.plainoss.speedometer.data.SETTINGS_FILE_NAME
import app.plainoss.speedometer.data.SettingsStore
import app.plainoss.speedometer.data.TripCheckpointStore
import app.plainoss.speedometer.data.TripStore
import app.plainoss.speedometer.data.settingsDataStore
import app.plainoss.speedometer.platform.IosAlertSink
import app.plainoss.speedometer.platform.IosLocationFeed
import app.plainoss.speedometer.platform.epochMs
import app.plainoss.speedometer.platform.uptimeMs
import app.plainoss.speedometer.session.SpeedSession
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSLocale
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask
import platform.Foundation.countryCode
import platform.Foundation.currentLocale

/**
 * The iOS process's one session and stores, mirroring Android's SpeedometerApp. Files live in
 * Application Support/Speedometer (excluded from iCloud backup): the settings DataStore,
 * `trips/` and `checkpoint/`, in the same formats as on Android.
 */
object IosSpeedometer {
    private val scope = MainScope()

    private val dir: Path by lazy { appDirectory() }

    val locationFeed: IosLocationFeed by lazy { IosLocationFeed() }

    val tripStore: TripStore by lazy { TripStore(dir / "trips") }

    val session: SpeedSession by lazy {
        SpeedSession(
            scope,
            SettingsStore(settingsDataStore((dir / "datastore" / SETTINGS_FILE_NAME).toString())) {
                defaultSpeedUnit(NSLocale.currentLocale.countryCode)
            },
            tripStore,
            TripCheckpointStore(dir / "checkpoint"),
            locationFeed,
            IosAlertSink(),
            elapsedClock = ::uptimeMs,
            wallClock = ::epochMs,
        )
    }

    /** iOS has no Float. */
    val floatShowing = MutableStateFlow(false)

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

    @OptIn(ExperimentalForeignApi::class)
    private fun appDirectory(): Path {
        val files = NSFileManager.defaultManager
        val base = files.URLForDirectory(NSApplicationSupportDirectory, NSUserDomainMask, null, true, null)
            ?: error("No Application Support directory")
        val url = base.URLByAppendingPathComponent("Speedometer", isDirectory = true) ?: base
        files.createDirectoryAtURL(url, withIntermediateDirectories = true, attributes = null, error = null)
        // Like Android's backup rules: trips and settings stay on this phone.
        url.setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
        return requireNotNull((url as NSURL).path) { "No path for $url" }.toPath()
    }
}
