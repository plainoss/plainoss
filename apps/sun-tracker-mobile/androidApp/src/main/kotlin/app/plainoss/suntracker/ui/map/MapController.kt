package app.plainoss.suntracker.ui.map

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Offset
import app.plainoss.suntracker.BuildConfig
import app.plainoss.suntracker.geo.GeoPoint
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability

/** Whether this phone can show the map. */
object GoogleMaps {
    @Volatile private var cached: Boolean? = null

    /**
     * True when this build has a Maps API key and the phone has Google Play services. Without
     * them the Map tab shows the sun data without a base map. Decided once per process.
     */
    fun isAvailable(context: Context): Boolean = cached ?: run {
        val playServices = runCatching {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
        }.getOrDefault(false)
        (BuildConfig.MAPS_API_KEY.isNotBlank() && playServices).also { cached = it }
    }
}

/**
 * The live map as the Compose overlays see it. Reading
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
     * (Google Maps zoom: the world is 256 dp wide at zoom 0), keeping the rotation. The first call jumps;
     * later calls animate.
     */
    fun focus(point: GeoPoint, zoom: Double, topPaddingPx: Float, bottomPaddingPx: Float)

    fun resetNorth()

    fun retryStyle()
}
