package app.plainoss.suntracker.ui.map

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/** Screen geometry for the map overlays; plain math so it is covered by JVM tests. */
object MapGeometry {
    private const val RAD = PI / 180.0
    private const val EARTH_CIRCUMFERENCE_M = 40_075_016.686

    /** MapLibre's world is 512 logical (dp) pixels wide at zoom 0. */
    private const val WORLD_DP_AT_ZOOM_0 = 512.0
    const val MIN_ZOOM = 2.0
    const val MAX_ZOOM = 21.0

    /**
     * Point at [radius] px from [center] in compass direction [azimuth], on a map rotated by
     * [bearing] (the camera bearing; 0 = north up). Mercator keeps local angles, so a ground
     * bearing maps to a screen angle with only the camera rotation removed.
     */
    fun polar(center: Offset, radius: Float, azimuth: Double, bearing: Double = 0.0): Offset {
        val angle = (azimuth - bearing) * RAD
        return Offset(center.x + radius * sin(angle).toFloat(), center.y - radius * cos(angle).toFloat())
    }

    /**
     * Clips segment [a]→[b] to [rect] (Liang–Barsky). Returns null when the segment lies
     * completely outside; the second point differs from [b] when the segment was cut.
     */
    fun clip(a: Offset, b: Offset, rect: Rect): Pair<Offset, Offset>? {
        val dx = b.x - a.x
        val dy = b.y - a.y
        var t0 = 0f
        var t1 = 1f
        val checks = listOf(-dx to a.x - rect.left, dx to rect.right - a.x, -dy to a.y - rect.top, dy to rect.bottom - a.y)
        for ((p, q) in checks) {
            if (p == 0f) {
                if (q < 0f) return null
                continue
            }
            val r = q / p
            if (p < 0f) {
                if (r > t1) return null
                if (r > t0) t0 = r
            } else {
                if (r < t0) return null
                if (r < t1) t1 = r
            }
        }
        return Offset(a.x + t0 * dx, a.y + t0 * dy) to Offset(a.x + t1 * dx, a.y + t1 * dy)
    }

    /** Zoom at which [meters] on the ground at [latitude] spans [targetDp] on screen. */
    fun zoomForLength(meters: Double, targetDp: Double, latitude: Double): Double {
        val worldMeters = EARTH_CIRCUMFERENCE_M * cos(latitude * RAD).coerceAtLeast(0.01)
        val zoom = ln(worldMeters * targetDp / (WORLD_DP_AT_ZOOM_0 * meters.coerceAtLeast(0.01))) / ln(2.0)
        return zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    /** Radius of the compass ring: fits the free area around [center], within [minPx]..[maxPx]. */
    fun ringRadius(center: Offset, visible: Rect, minPx: Float, maxPx: Float): Float {
        val room = min(min(center.x - visible.left, visible.right - center.x), min(center.y - visible.top, visible.bottom - center.y))
        return room.coerceIn(minPx, maxPx)
    }

    /** Indices of [points] to label so that no two labels are closer than [minDistance] px. */
    fun spacedIndices(points: List<Offset>, minDistance: Float): List<Int> {
        val kept = mutableListOf<Int>()
        points.forEachIndexed { i, p ->
            if (kept.none { hypot(points[it].x - p.x, points[it].y - p.y) < minDistance }) kept += i
        }
        return kept
    }

    private val winds = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")

    /** Eight-wind name for spoken descriptions, e.g. "north-east". */
    fun windName(azimuth: Double): String = winds[(((azimuth % 360 + 360) % 360 + 22.5) / 45).toInt() % 8]

    /**
     * Layout of the side-elevation drawing: the sun on the left shines past a pole whose shadow
     * falls to the right. Returns null when the sun is too low for a shadow.
     */
    fun sideElevation(altitude: Double, width: Float, height: Float): SideElevation? {
        if (altitude < 0.5) return null
        val margin = min(width, height) * 0.08f
        val groundY = height - margin
        val poleX = width * 0.34f
        val poleTop = Offset(poleX, groundY - (groundY - margin) * 0.62f)
        val poleHeight = groundY - poleTop.y
        val a = altitude * RAD
        val shadow = (poleHeight / tan(a)).toFloat()
        val room = width - margin - poleX
        val clipped = shadow > room
        val tipX = poleX + min(shadow, room)
        // The ray meets the ground at the tip, or leaves the drawing at its right edge.
        val rayEnd = if (clipped) Offset(tipX, poleTop.y + (room * tan(a)).toFloat()) else Offset(tipX, groundY)
        val back = min((poleX - margin) / cos(a), (poleTop.y - margin) / sin(a)).toFloat()
        val sun = Offset(poleX - back * cos(a).toFloat(), poleTop.y - back * sin(a).toFloat())
        return SideElevation(groundY, Offset(poleX, groundY), poleTop, tipX, rayEnd, sun, clipped)
    }
}

/** Points of the side-elevation diagram in px; [clipped] when the shadow runs past the drawing. */
data class SideElevation(
    val groundY: Float,
    val poleBase: Offset,
    val poleTop: Offset,
    val shadowTipX: Float,
    val rayEnd: Offset,
    val sun: Offset,
    val clipped: Boolean,
)
