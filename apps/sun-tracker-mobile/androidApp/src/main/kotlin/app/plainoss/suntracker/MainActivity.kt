package app.plainoss.suntracker

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plainoss.suntracker.ui.SunApp
import app.plainoss.suntracker.ui.i18n.applyFormatLabels
import app.plainoss.suntracker.ui.theme.SunTheme

class MainActivity : ComponentActivity() {
    private val viewModel: SunViewModel by viewModels()

    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it }) viewModel.useDeviceLocation()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyFormatLabels(resources)
        enableEdgeToEdge()
        setContent {
            val ui by viewModel.state.collectAsStateWithLifecycle()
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
