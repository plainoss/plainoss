package app.plainoss.suntracker.ui.map

import android.graphics.PointF
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import app.plainoss.suntracker.BuildConfig
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.geo.GeoPoint
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet

/**
 * Base maps. Vector styles come from OpenFreeMap (free, keyless). Satellite imagery is drawn
 * beneath the Streets style's labels and roads, as a hybrid; its source is set at build time
 * (see the README) and the option is hidden if that is left empty.
 */
object MapStyles {
    private const val STREETS = "https://tiles.openfreemap.org/styles/liberty"
    private const val LIGHT = "https://tiles.openfreemap.org/styles/positron"
    private const val DARK = "https://tiles.openfreemap.org/styles/dark"

    val satelliteTiles: String = BuildConfig.SATELLITE_TILES
    val satelliteAttribution: String = BuildConfig.SATELLITE_ATTRIBUTION

    /** Styles the [backend] can show; MapLibre offers Satellite only when imagery is configured. */
    fun available(backend: MapBackend): List<MapStyle> = when (backend) {
        MapBackend.Google -> listOf(MapStyle.Streets, MapStyle.Dark, MapStyle.Satellite)
        MapBackend.MapLibre -> MapStyle.entries.filter { it != MapStyle.Satellite || satelliteTiles.isNotBlank() }
    }

    /** The style the map shows for [style], falling back when the backend cannot show it. */
    fun resolve(style: MapStyle, backend: MapBackend): MapStyle =
        if (style in available(backend)) style else MapStyle.Default

    internal fun url(style: MapStyle): String = when (resolve(style, MapBackend.MapLibre)) {
        MapStyle.Streets, MapStyle.Satellite -> STREETS
        MapStyle.Light -> LIGHT
        MapStyle.Dark -> DARK
    }
}

/** The live MapLibre map; see [MapController]. */
@Stable
class MapLibreController : MapController {
    var map: MapLibreMap? by mutableStateOf(null)
        internal set

    override val isReady: Boolean get() = map != null

    override var cameraVersion by mutableIntStateOf(0)
        private set

    override var bearing by mutableDoubleStateOf(0.0)
        private set

    override var offline by mutableStateOf(false)
        internal set

    /** False until the camera was first moved to the pin, so that first move is not animated. */
    internal var positioned = false


    internal fun onCameraChanged() {
        map?.let { bearing = it.cameraPosition.bearing }
        cameraVersion++
    }

    override fun toScreen(point: GeoPoint): Offset? {
        cameraVersion // Subscribe draw code to camera changes.
        val p = map?.projection?.toScreenLocation(LatLng(point.latitude, point.longitude)) ?: return null
        return Offset(p.x, p.y)
    }

    override fun fromScreen(offset: Offset): GeoPoint? {
        val latLng = map?.projection?.fromScreenLocation(PointF(offset.x, offset.y)) ?: return null
        return GeoPoint(latLng.latitude.coerceIn(-90.0, 90.0), latLng.wrap().longitude.coerceIn(-180.0, 180.0))
    }

    override fun cameraTarget(): GeoPoint? {
        cameraVersion
        val target = map?.cameraPosition?.target ?: return null
        return GeoPoint(target.latitude.coerceIn(-90.0, 90.0), target.longitude.coerceIn(-180.0, 180.0))
    }

    override fun focus(point: GeoPoint, zoom: Double, topPaddingPx: Float, bottomPaddingPx: Float) {
        val map = map ?: return
        val camera = CameraPosition.Builder()
            .target(LatLng(point.latitude, point.longitude))
            .zoom(zoom)
            .bearing(map.cameraPosition.bearing)
            .tilt(0.0)
            .padding(0.0, topPaddingPx.toDouble(), 0.0, bottomPaddingPx.toDouble())
            .build()
        val update = CameraUpdateFactory.newCameraPosition(camera)
        if (positioned) map.animateCamera(update, ANIMATION_MILLIS) else map.moveCamera(update)
        positioned = true
    }

    override fun resetNorth() {
        map?.animateCamera(CameraUpdateFactory.bearingTo(0.0), ANIMATION_MILLIS)
    }

    /** The style currently loaded; reset when the map view is recreated. */
    internal var style: MapStyle? = null

    /** Loads [requested] unless it is already the current style. */
    internal fun applyStyle(requested: MapStyle, force: Boolean = false) {
        val map = map ?: return
        val target = MapStyles.resolve(requested, MapBackend.MapLibre)
        if (!force && target == style) return
        style = target
        offline = false
        map.setStyle(Style.Builder().fromUri(MapStyles.url(target))) { loaded ->
            if (target == MapStyle.Satellite) addSatellite(loaded)
        }
    }

    override fun retryStyle() {
        style?.let { applyStyle(it, force = true) }
    }

    /**
     * Puts imagery above the Streets style's land, water and building fills but below its
     * roads and labels, so street names stay readable on the photo.
     */
    private fun addSatellite(style: Style) {
        val tiles = TileSet("2.2.0", MapStyles.satelliteTiles).apply {
            attribution = MapStyles.satelliteAttribution
            // Beyond its native zoom MapLibre enlarges the last level instead of showing nothing.
            maxZoom = BuildConfig.SATELLITE_MAX_ZOOM.toFloat()
        }
        style.addSource(RasterSource(SATELLITE_ID, tiles, SATELLITE_TILE_SIZE))
        val firstAboveImagery = style.layers.firstOrNull { layer ->
            layer is SymbolLayer || layer is LineLayer && layer.sourceLayer in ROAD_SOURCE_LAYERS
        }
        val imagery = RasterLayer(SATELLITE_ID, SATELLITE_ID)
        if (firstAboveImagery != null) style.addLayerBelow(imagery, firstAboveImagery.id) else style.addLayer(imagery)
        // Area fills drawn later (3D buildings, plaza patterns) would hide the photo.
        // Footpaths and steps turn the photo into dotted noise; roads and labels stay.
        style.layers.dropWhile { it.id != SATELLITE_ID }.drop(1)
            .filter { it is FillLayer || it is FillExtrusionLayer || HIDDEN_ON_IMAGERY.any(it.id::contains) }
            .forEach { it.setProperties(PropertyFactory.visibility(Property.NONE)) }
    }

    private companion object {
        const val ANIMATION_MILLIS = 600
        const val SATELLITE_ID = "satellite"
        const val SATELLITE_TILE_SIZE = 256

        /** OpenMapTiles road layers; lines from other layers (boundaries, water) stay under the photo. */
        val ROAD_SOURCE_LAYERS = setOf("transportation", "transportation_name")

        /** Layer id fragments of minor ways in the OpenFreeMap Liberty style. */
        val HIDDEN_ON_IMAGERY = listOf("path", "pedestrian", "steps", "track", "cablecar")
    }
}
