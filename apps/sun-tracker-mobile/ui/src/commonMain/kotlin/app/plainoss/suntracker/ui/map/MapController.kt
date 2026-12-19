package app.plainoss.suntracker.ui.map

import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Offset
import app.plainoss.suntracker.geo.GeoPoint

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

    /** Keeps the camera centre and the map's logo inside the area not covered by bars and cards. */
    fun setPadding(top: Int, bottom: Int)

    fun resetNorth()

    fun retryStyle()
}

/** Stands in for the map on devices or builds without one; the overlay then draws nothing map-bound. */
internal object NoMapController : MapController {
    override val isReady = false
    override val cameraVersion = 0
    override val bearing = 0.0
    override val offline = false
    override fun toScreen(point: GeoPoint): Offset? = null
    override fun fromScreen(offset: Offset): GeoPoint? = null
    override fun cameraTarget(): GeoPoint? = null
    override fun focus(point: GeoPoint, zoom: Double, topPaddingPx: Float, bottomPaddingPx: Float) = Unit
    override fun setPadding(top: Int, bottom: Int) = Unit
    override fun resetNorth() = Unit
    override fun retryStyle() = Unit
}
