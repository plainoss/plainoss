package app.plainoss.suntracker

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.plainoss.suntracker.data.PlaceStore
import app.plainoss.suntracker.platform.AndroidPlaceLookup
import app.plainoss.suntracker.platform.AndroidSunPlatform
import app.plainoss.suntracker.platform.LocalSunPlatform
import app.plainoss.suntracker.platform.SettingsStore
import app.plainoss.suntracker.ui.SunApp
import app.plainoss.suntracker.ui.theme.SunTheme

class MainActivity : ComponentActivity() {
    private val viewModel: SunViewModel by viewModels {
        viewModelFactory {
            initializer { SunViewModel(PlaceStore(SettingsStore.get(applicationContext)), AndroidPlaceLookup(applicationContext)) }
        }
    }

    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it }) viewModel.useDeviceLocation() else viewModel.onLocationPermissionDenied()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val platform = AndroidSunPlatform(this)
        setContent {
            val ui by viewModel.state.collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalSunPlatform provides platform) {
                SunTheme {
                    SunApp(
                        ui = ui,
                        actions = viewModel,
                        onRequestLocationPermission = ::requestLocation,
                        onDismissLocatingStatus = viewModel::dismissLocatingStatus,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResume()
    }

    private fun requestLocation() {
        if (viewModel.hasLocationPermission()) {
            viewModel.useDeviceLocation()
        } else {
            locationPermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
        }
    }
}
