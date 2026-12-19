package app.plainoss.suntracker.ui.ar

import kotlin.math.atan
import kotlin.math.tan
import kotlin.test.Test
import kotlin.test.assertEquals

class CameraFovTest {
    /** A typical main camera: 4.0 mm lens on a 5.6 × 4.2 mm (4:3) sensor mounted at 90°. */
    private val typical = CameraOptics(focalLengthMm = 4.0, sensorWidthMm = 5.6, sensorHeightMm = 4.2, sensorOrientation = 90)

    private fun fov(halfSizeMm: Double, focal: Double = 4.0) = 2 * atan(halfSizeMm / focal) * DEG

    @Test
    fun portraitPhoneSeesTheSensorsLongSideVertically() {
        // The 4.2 × 5.6 upright image is relatively wider than a 9:16 view, so its full height shows.
        val v = CameraFov.verticalDegrees(typical, 4.0 / 3.0, displayRotationDegrees = 0, viewWidth = 1080.0, viewHeight = 1920.0)
        assertEquals(fov(2.8), v, 1e-9)
        assertEquals(69.98, v, 0.01)
    }

    @Test
    fun landscapeViewCropsTopAndBottom() {
        // Upright image 5.6 × 4.2 is narrower than 16:9, so FILL_CENTER crops its height to 5.6 / (16/9).
        val v = CameraFov.verticalDegrees(typical, 4.0 / 3.0, displayRotationDegrees = 90, viewWidth = 1920.0, viewHeight = 1080.0)
        assertEquals(fov(5.6 / (1920.0 / 1080.0) / 2), v, 1e-9)
        assertEquals(42.98, v, 0.01)
    }

    @Test
    fun squarishPortraitViewCropsTheHeight() {
        val v = CameraFov.verticalDegrees(typical, 4.0 / 3.0, displayRotationDegrees = 0, viewWidth = 1000.0, viewHeight = 1000.0)
        assertEquals(fov(2.1), v, 1e-9)
    }

    @Test
    fun wideStreamIsCroppedFromTheSensorFirst() {
        // A 16:9 stream uses 5.6 × 3.15 mm; upright that is exactly 9:16, matching the view.
        val v = CameraFov.verticalDegrees(typical, 16.0 / 9.0, displayRotationDegrees = 0, viewWidth = 1080.0, viewHeight = 1920.0)
        assertEquals(fov(2.8), v, 1e-9)
    }

    @Test
    fun narrowerSensorIsCroppedToTheStreamAspect() {
        // A 1:1 sensor streaming 4:3 keeps its full width and loses height.
        val square = typical.copy(sensorWidthMm = 5.0, sensorHeightMm = 5.0)
        val v = CameraFov.verticalDegrees(square, 4.0 / 3.0, displayRotationDegrees = 0, viewWidth = 1080.0, viewHeight = 1920.0)
        assertEquals(fov(2.5), v, 1e-9)
    }

    @Test
    fun fallbackIsSixtyDegreesInPortrait() {
        assertEquals(60.0, CameraFov.fallbackDegrees(1080.0, 1920.0), 1e-9)
    }

    @Test
    fun fallbackInLandscapeKeepsTheSameLens() {
        val v = CameraFov.fallbackDegrees(1920.0, 1080.0)
        assertEquals(2 * atan(tan(30 * RAD) * 1080.0 / 1920.0) * DEG, v, 1e-9)
    }
}
