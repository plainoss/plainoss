package app.plainoss.suntracker.ui.map

import android.content.Context
import android.view.Gravity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.geo.GeoPoint
import org.maplibre.android.MapLibre
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView

/**
 * A MapLibre [MapView] hosted in Compose. It follows the screen's lifecycle, reports camera
 * changes and long presses, and switches to [mapStyle] whenever it changes.
 *
 * @param attributionBottomPx keeps the required attribution button clear of the bottom card.
 */
@Composable
fun MapLibreView(
    controller: MapLibreController,
    mapStyle: MapStyle,
    attributionBottomPx: Int,
    onLongPress: (GeoPoint) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val marginPx = with(LocalDensity.current) { 8.dp.roundToPx() }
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
        mapView.addOnDidFailLoadingMapListener { controller.offline = true }
        mapView.addOnDidFinishLoadingStyleListener { controller.offline = false }
        mapView.getMapAsync { map ->
            map.uiSettings.apply {
                isTiltGesturesEnabled = false
                isCompassEnabled = false // The screen shows its own north-up button.
                isLogoEnabled = false
                attributionGravity = Gravity.BOTTOM or Gravity.START
            }
            map.addOnCameraMoveListener(controller::onCameraChanged)
            map.addOnCameraIdleListener(controller::onCameraChanged)
            map.addOnMapLongClickListener { latLng ->
                currentOnLongPress(GeoPoint(latLng.latitude.coerceIn(-90.0, 90.0), latLng.wrap().longitude.coerceIn(-180.0, 180.0)))
                true
            }
            controller.map = map
        }
        onDispose {
            controller.map = null
            controller.style = null
            controller.positioned = false
        }
    }

    LaunchedEffect(controller.map, mapStyle) { controller.applyStyle(mapStyle) }

    LaunchedEffect(controller.map, attributionBottomPx) {
        controller.map?.uiSettings?.setAttributionMargins(marginPx, 0, 0, attributionBottomPx + marginPx)
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private fun createMapView(context: Context): MapView {
    MapLibre.getInstance(context.applicationContext)
    // A TextureView blends with Compose transitions and the translucent card above it.
    val options = MapLibreMapOptions.createFromAttributes(context).textureMode(true)
    return MapView(context, options).apply { onCreate(null) }
}
