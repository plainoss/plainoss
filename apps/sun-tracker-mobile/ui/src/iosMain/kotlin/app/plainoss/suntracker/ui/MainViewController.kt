package app.plainoss.suntracker.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.window.ComposeUIViewController
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plainoss.suntracker.SunViewModel
import app.plainoss.suntracker.data.PlaceStore
import app.plainoss.suntracker.data.SETTINGS_FILE_NAME
import app.plainoss.suntracker.data.settingsDataStore
import app.plainoss.suntracker.platform.IosPlaceLookup
import app.plainoss.suntracker.platform.IosSunPlatform
import app.plainoss.suntracker.platform.LocalSunPlatform
import app.plainoss.suntracker.platform.SunHostController
import app.plainoss.suntracker.ui.theme.SunTheme
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIViewController

/**
 * The whole app for the iOS host (`iosApp`), which makes this its window's root view controller.
 * Wires the view model, Core Location permission and the iOS [IosSunPlatform] together, like
 * the Android app's `MainActivity`. Call once, on the main thread.
 */
fun MainViewController(): UIViewController {
    val host = SunHostController()
    val platform = IosSunPlatform(host)
    val lookup = IosPlaceLookup()
    val viewModel = SunViewModel(PlaceStore(IosSettingsStore.get()), lookup)

    fun requestLocation() {
        // After a denial iOS shows no prompt; the view model then reports the missing permission.
        if (lookup.hasLocationPermission()) viewModel.useDeviceLocation() else lookup.requestPermission(viewModel::useDeviceLocation)
    }

    host.content = ComposeUIViewController {
        val ui by viewModel.state.collectAsStateWithLifecycle()
        LifecycleResumeEffect(viewModel) {
            viewModel.onResume()
            onPauseOrDispose { }
        }
        CompositionLocalProvider(LocalSunPlatform provides platform) {
            SunTheme {
                SunApp(
                    ui = ui,
                    actions = viewModel,
                    onRequestLocationPermission = remember { { requestLocation() } },
                    onDismissLocatingStatus = viewModel::dismissLocatingStatus,
                )
            }
        }
    }
    return host
}

/** DataStore allows only one active instance per file and process. */
private object IosSettingsStore {
    val instance: DataStore<Preferences> by lazy { settingsDataStore(settingsPath()) }

    fun get(): DataStore<Preferences> = instance
}

/** `Library/Application Support/sun_tracker.preferences_pb`, which iOS backs up with the app. */
@OptIn(ExperimentalForeignApi::class)
private fun settingsPath(): String {
    val directory = NSFileManager.defaultManager.URLForDirectory(
        NSApplicationSupportDirectory,
        NSUserDomainMask,
        appropriateForURL = null,
        create = true,
        error = null,
    )?.path ?: error("No Application Support directory")
    return "$directory/$SETTINGS_FILE_NAME"
}
