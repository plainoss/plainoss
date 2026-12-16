package app.plainoss.suntracker.platform

import android.graphics.Point
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.ui.map.MapController
import app.plainoss.suntracker.ui.map.MapStyles
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapColorScheme
import com.google.android.gms.maps.model.MapStyleOptions
import kotlin.math.roundToInt

private val NoPoiStreetsStyle = MapStyleOptions(
    """[{"featureType":"poi","stylers":[{"visibility":"off"}]},{"featureType":"transit","stylers":[{"visibility":"off"}]}]""",
)

private val NoPoiDarkStyle = MapStyleOptions(
    """
    [
      {"elementType":"geometry","stylers":[{"color":"#1d2334"}]},
      {"elementType":"labels.text.fill","stylers":[{"color":"#9ba3ba"}]},
      {"elementType":"labels.text.stroke","stylers":[{"color":"#141826"}]},
      {"featureType":"poi","stylers":[{"visibility":"off"}]},
      {"featureType":"transit","stylers":[{"visibility":"off"}]},
      {"featureType":"road","elementType":"geometry","stylers":[{"color":"#2a324a"}]},
      {"featureType":"road","elementType":"labels.text.fill","stylers":[{"color":"#8a92aa"}]},
      {"featureType":"water","elementType":"geometry","stylers":[{"color":"#0e1424"}]}
    ]
    """.trimIndent(),
)

/** The live Google map; see [MapController]. */
@Stable
class GoogleMapController : MapController {
    var map: GoogleMap? by mutableStateOf(null)
        internal set

    override val isReady: Boolean get() = map != null

    override var cameraVersion by mutableIntStateOf(0)
        private set

    override var bearing by mutableDoubleStateOf(0.0)
        private set

    // Google's SDK retries tiles itself and reports no load failure to apps.
    override val offline: Boolean = false

    internal var positioned = false
    private var paddingTop = 0
    private var paddingBottom = 0

    internal fun onCameraChanged() {
        map?.let { bearing = it.cameraPosition.bearing.toDouble() }
        cameraVersion++
    }

    override fun toScreen(point: GeoPoint): Offset? {
        cameraVersion // Subscribe draw code to camera changes.
        val p = map?.projection?.toScreenLocation(LatLng(point.latitude, point.longitude)) ?: return null
        return Offset(p.x.toFloat(), p.y.toFloat())
    }

    override fun fromScreen(offset: Offset): GeoPoint? {
        val latLng = map?.projection?.fromScreenLocation(Point(offset.x.roundToInt(), offset.y.roundToInt())) ?: return null
        return GeoPoint(latLng.latitude.coerceIn(-90.0, 90.0), latLng.longitude.coerceIn(-180.0, 180.0))
    }

    override fun cameraTarget(): GeoPoint? {
        cameraVersion
        val target = map?.cameraPosition?.target ?: return null
        return GeoPoint(target.latitude.coerceIn(-90.0, 90.0), target.longitude.coerceIn(-180.0, 180.0))
    }

    override fun focus(point: GeoPoint, zoom: Double, topPaddingPx: Float, bottomPaddingPx: Float) {
        val map = map ?: return
        setPadding(topPaddingPx.toInt(), bottomPaddingPx.toInt())
        val camera = CameraPosition.Builder()
            .target(LatLng(point.latitude, point.longitude))
            .zoom(zoom.toFloat().coerceAtMost(map.maxZoomLevel))
            .bearing(map.cameraPosition.bearing)
            .tilt(0f)
            .build()
        val update = CameraUpdateFactory.newCameraPosition(camera)
        if (positioned) map.animateCamera(update, ANIMATION_MILLIS, null) else map.moveCamera(update)
        positioned = true
    }

    override fun setPadding(top: Int, bottom: Int) {
        // Remember only what reached a live map, so a call before it is ready is not skipped later.
        val map = map ?: return
        if (top == paddingTop && bottom == paddingBottom) return
        paddingTop = top
        paddingBottom = bottom
        map.setPadding(0, top, 0, bottom)
    }

    /** Forgets the applied padding when the map view goes away, so a new one gets it again. */
    internal fun resetPadding() {
        paddingTop = 0
        paddingBottom = 0
    }

    override fun resetNorth() {
        val map = map ?: return
        val camera = CameraPosition.Builder(map.cameraPosition).bearing(0f).build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(camera), ANIMATION_MILLIS, null)
    }

    override fun retryStyle() = Unit

    internal fun applyStyle(style: MapStyle) {
        val map = map ?: return
        when (MapStyles.resolve(style)) {
            MapStyle.Streets -> {
                map.mapType = GoogleMap.MAP_TYPE_NORMAL
                map.mapColorScheme = MapColorScheme.LIGHT
                map.setMapStyle(NoPoiStreetsStyle)
            }
            MapStyle.Dark -> {
                map.mapType = GoogleMap.MAP_TYPE_NORMAL
                map.mapColorScheme = MapColorScheme.DARK
                map.setMapStyle(NoPoiDarkStyle)
            }
            MapStyle.Satellite -> {
                map.mapType = GoogleMap.MAP_TYPE_HYBRID
                map.setMapStyle(null)
            }
        }
    }

    private companion object {
        const val ANIMATION_MILLIS = 600
    }
}
