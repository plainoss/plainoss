package app.plainoss.suntracker.ui.ar

import kotlin.math.atan
import kotlin.math.tan

/**
 * Optics of the back camera, in the sensor's own (landscape) orientation.
 *
 * @property focalLengthMm lens focal length.
 * @property sensorWidthMm physical width of the active pixel area along the sensor's long side.
 * @property sensorHeightMm physical height of the active pixel area.
 * @property sensorOrientation clockwise degrees the sensor image must turn to be upright on the
 *   device's natural orientation (`SENSOR_ORIENTATION`, 90 on most phones).
 */
data class CameraOptics(
    val focalLengthMm: Double,
    val sensorWidthMm: Double,
    val sensorHeightMm: Double,
    val sensorOrientation: Int,
)

/** What the overlay needs to know about the running camera to match its field of view. */
data class CameraFrame(val optics: CameraOptics?, val streamAspect: Double)

/**
 * Field of view of what is actually on screen. The chain is:
 * 1. the preview stream is a centred crop of the sensor to the stream's aspect ratio;
 * 2. it is rotated upright for the display, swapping width and height at 90° or 270°;
 * 3. PreviewView's FILL_CENTER scales it to cover the view and crops the overflow.
 * The visible sensor height h then gives the pinhole field of view 2·atan(h / 2f).
 */
object CameraFov {
    /** Used when the camera reports no optics: a typical phone main camera held in portrait. */
    const val FALLBACK_PORTRAIT_DEGREES = 60.0

    /**
     * Vertical field of view in degrees for a [viewWidth]×[viewHeight] view.
     *
     * @param streamAspect long side over short side of the preview stream (4:3 by default in CameraX).
     * @param displayRotationDegrees 0, 90, 180 or 270 from `Display.rotation`.
     */
    fun verticalDegrees(
        optics: CameraOptics,
        streamAspect: Double,
        displayRotationDegrees: Int,
        viewWidth: Double,
        viewHeight: Double,
    ): Double {
        val sensorAspect = optics.sensorWidthMm / optics.sensorHeightMm
        val (streamW, streamH) = if (sensorAspect > streamAspect) {
            optics.sensorHeightMm * streamAspect to optics.sensorHeightMm
        } else {
            optics.sensorWidthMm to optics.sensorWidthMm / streamAspect
        }
        val relativeRotation = ((optics.sensorOrientation - displayRotationDegrees) % 360 + 360) % 360
        val sideways = relativeRotation == 90 || relativeRotation == 270
        val shownW = if (sideways) streamH else streamW
        val shownH = if (sideways) streamW else streamH
        val viewAspect = viewWidth / viewHeight
        // FILL_CENTER: if the image is relatively wider than the view, its full height is visible.
        val visibleH = if (shownW / shownH >= viewAspect) shownH else shownW / viewAspect
        return 2 * atan(visibleH / (2 * optics.focalLengthMm)) * DEG
    }

    /** Fallback vertical field of view for a view of this shape when optics are unknown. */
    fun fallbackDegrees(viewWidth: Double, viewHeight: Double): Double {
        if (viewHeight >= viewWidth) return FALLBACK_PORTRAIT_DEGREES
        // Same lens turned sideways: the portrait view's horizontal angle becomes the vertical one.
        return 2 * atan(tan(FALLBACK_PORTRAIT_DEGREES / 2 * RAD) * viewHeight / viewWidth) * DEG
    }
}
