package app.plainoss.suntracker.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.window.ComposeUIViewController
import app.plainoss.suntracker.SunViewModel
import app.plainoss.suntracker.data.PlaceLookup
import app.plainoss.suntracker.data.PlaceStore
import app.plainoss.suntracker.data.settingsDataStore
import app.plainoss.suntracker.platform.LocalSunPlatform
import app.plainoss.suntracker.platform.SunPlatform
import app.plainoss.suntracker.ui.theme.SunTheme
import platform.UIKit.UIViewController

/**
 * The whole app for an iOS host. The iOS app supplies Kotlin implementations of [SunPlatform]
 * (MapKit, AVFoundation, Core Motion) and [PlaceLookup] (Core Location, CLGeocoder), and the
 * absolute path of the settings file in its Application Support directory.
 */
fun MainViewController(
    platform: SunPlatform,
    lookup: PlaceLookup,
    settingsPath: String,
    onRequestLocationPermission: () -> Unit,
): UIViewController = ComposeUIViewController {
    val viewModel = remember { SunViewModel(PlaceStore(settingsDataStore(settingsPath)), lookup) }
    val ui by viewModel.state.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalSunPlatform provides platform) {
        SunTheme {
            SunApp(
                ui = ui,
                actions = viewModel,
                onRequestLocationPermission = onRequestLocationPermission,
                onDismissLocatingStatus = viewModel::dismissLocatingStatus,
            )
        }
    }
}
