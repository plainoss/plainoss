package app.plainoss.suntracker.platform

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.geo.GeoPoint
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.MapsInitializer
import com.google.android.gms.maps.model.MapStyleOptions

/** Hides noisy commercial POIs and transit labels so the sun path and shadow overlay stay clear. */
private val NoPoiMapStyle = MapStyleOptions(
    """
    [
      {
        "featureType": "poi",
        "stylers": [{ "visibility": "off" }]
      },
      {
        "featureType": "transit",
        "stylers": [{ "visibility": "off" }]
      }
    ]
    """.trimIndent(),
)

/**
 * A Google Maps [MapView] hosted in Compose. It follows the screen's lifecycle, reports camera
 * changes and long presses, and switches map type when [mapStyle] changes. Google's own
 * buttons are hidden because the screen has its own; Google's logo stays visible as required.
 */
@Composable
fun GoogleMapView(
    controller: GoogleMapController,
    mapStyle: MapStyle,
    onLongPress: (GeoPoint) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mapView = remember { createMapView(context) }
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    DisposableEffect(lifecycle, mapView) {
        // ON_DESTROY is left to onDispose so the view is destroyed exactly once.
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            mapView.onDestroy()
        }
    }

    DisposableEffect(mapView) {
        mapView.getMapAsync { map ->
            map.uiSettings.apply {
                isCompassEnabled = false
                isMapToolbarEnabled = false
                isMyLocationButtonEnabled = false
                isZoomControlsEnabled = false
                isTiltGesturesEnabled = false
                isIndoorLevelPickerEnabled = false
            }
            map.isBuildingsEnabled = false
            map.setMapStyle(NoPoiMapStyle)
            map.setOnCameraMoveListener(controller::onCameraChanged)
            map.setOnCameraIdleListener(controller::onCameraChanged)
            map.setOnMapLongClickListener { latLng ->
                currentOnLongPress(GeoPoint(latLng.latitude.coerceIn(-90.0, 90.0), latLng.longitude.coerceIn(-180.0, 180.0)))
            }
            controller.map = map
        }
        onDispose {
            controller.map = null
            controller.positioned = false
            controller.resetPadding()
        }
    }

    LaunchedEffect(controller.map, mapStyle) { controller.applyStyle(mapStyle) }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private fun createMapView(context: Context): MapView {
    MapsInitializer.initialize(context.applicationContext, MapsInitializer.Renderer.LATEST, null)
    return MapView(context, GoogleMapOptions().liteMode(false)).apply { onCreate(null) }
}
