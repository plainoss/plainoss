package app.plainoss.suntracker.ui.ar

import androidx.compose.runtime.Stable
import app.plainoss.suntracker.sky.CameraPose

/**
 * Where the phone is pointing. Both values are snapshot state: read [pose] only inside draw
 * code so orientation updates redraw the overlay without recomposing the screen.
 */
@Stable
interface PoseSource {
    /** False when the device has no sensors to tell where it points. */
    val available: Boolean

    /** Latest smoothed pose in true-north ENU coordinates, or null before the first reading or without sensors. */
    val pose: CameraPose?

    /** True while the compass reports it needs calibrating. */
    val compassUnreliable: Boolean

    /** Correction added to the compass heading after aligning with the real sun, in degrees. */
    val headingOffset: Double

    /** Sets the heading correction; see [HeadingAlignment]. */
    fun applyHeadingOffset(degrees: Double)
}

/**
 * Lines the view up with the real sun. Magnetic compasses are easily off by 10–40° indoors
 * or near metal, and a figure 8 cannot remove interference from the surroundings, but the sun's
 * true azimuth is known exactly: pointing the screen centre at it fixes the heading.
 */
object HeadingAlignment {
    /** The sun must be at least this high to be aimed at reliably. */
    const val MIN_SUN_ALTITUDE = 1.0

    /**
     * New offset when the screen centre, currently at [currentHeading] (which already includes
     * [currentOffset]), is pointed at a sun whose true azimuth is [sunAzimuth].
     */
    fun offsetFor(currentHeading: Double, sunAzimuth: Double, currentOffset: Double): Double =
        wrap180(currentOffset + wrap180(sunAzimuth - currentHeading))
}

/** Compass accuracy rules shared by the sensor and its tests. */
object CompassAccuracy {
    /** `SensorManager.SENSOR_STATUS_ACCURACY_LOW`; anything at or below it is not trustworthy. */
    private const val STATUS_LOW = 1

    /** Rotation-vector heading error above which the hint appears, in degrees. */
    private const val MAX_HEADING_ERROR_DEGREES = 25.0

    /**
     * @param status accuracy reported for the sensor (`SENSOR_STATUS_*`).
     * @param headingErrorRadians the rotation vector's estimated heading accuracy, negative when not reported.
     */
    fun isUnreliable(status: Int, headingErrorRadians: Float): Boolean =
        status <= STATUS_LOW || headingErrorRadians * DEG > MAX_HEADING_ERROR_DEGREES
}
