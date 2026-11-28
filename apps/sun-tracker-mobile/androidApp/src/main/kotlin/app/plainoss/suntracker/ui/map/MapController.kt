package app.plainoss.suntracker.ui.map

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Offset
import app.plainoss.suntracker.BuildConfig
import app.plainoss.suntracker.geo.GeoPoint
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability

/** Which map library draws the Map tab. */
enum class MapBackend {
    /** Google Maps SDK: Google's map and imagery; needs an API key and Google Play services. */
    Google,

    /** MapLibre with OpenFreeMap: open data, works on every phone. */
    MapLibre,
    ;

    companion object {
        @Volatile private var cached: MapBackend? = null

        /**
         * Google Maps when this build has a Maps API key and the phone has Google Play services,
         * otherwise MapLibre. Decided once per process; the two are never mixed in one view.
         */
        fun preferred(context: Context): MapBackend = cached ?: run {
            val playServices = runCatching {
                GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
            }.getOrDefault(false)
            (if (BuildConfig.MAPS_API_KEY.isNotBlank() && playServices) Google else MapLibre).also { cached = it }
        }
    }
}

/**
 * The live map as the Compose overlays see it, independent of the map library. Reading
 * [cameraVersion] (directly or through [toScreen]) inside a draw block makes it redraw on
 * every camera change without recomposing the screen.
 */
@Stable
interface MapController {
    /** True once the map is ready for camera calls. */
    val isReady: Boolean

    val cameraVersion: Int

    /** Camera rotation in degrees clockwise from north. */
    val bearing: Double

    /** True when the map could not load, typically because the device is offline. */
    val offline: Boolean

    /** Screen pixels of [point] relative to the map's top-left corner. */
    fun toScreen(point: GeoPoint): Offset?

    /** The map location under [offset] (screen pixels from the map's top-left corner). */
    fun fromScreen(offset: Offset): GeoPoint?

    /** The camera's focal point, which the pin follows in move mode. */
    fun cameraTarget(): GeoPoint?

    /**
     * Centres [point] in the area between [topPaddingPx] and [bottomPaddingPx] at [zoom]
     * (web-mercator zoom of 512-dp tiles), keeping the rotation. The first call jumps;
     * later calls animate.
     */
    fun focus(point: GeoPoint, zoom: Double, topPaddingPx: Float, bottomPaddingPx: Float)

    fun resetNorth()

    fun retryStyle()
}
