package app.plainoss.babymonitor.media

import android.view.OrientationEventListener
import android.view.Surface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NurseryCameraTest {

    @Test
    fun snapsInitialSensorReadingsToCardinalAngles() {
        assertNull(snapDeviceOrientation(OrientationEventListener.ORIENTATION_UNKNOWN, null))
        assertEquals(0, snapDeviceOrientation(0, null))
        assertEquals(0, snapDeviceOrientation(44, null))
        assertEquals(90, snapDeviceOrientation(45, null))
        assertEquals(90, snapDeviceOrientation(134, null))
        assertEquals(180, snapDeviceOrientation(135, null))
        assertEquals(270, snapDeviceOrientation(270, null))
        assertEquals(0, snapDeviceOrientation(315, null))
        assertEquals(0, snapDeviceOrientation(359, null))
    }

    @Test
    fun preservesLastOrientationWhenPhoneLiesFlat() {
        assertEquals(270, snapDeviceOrientation(OrientationEventListener.ORIENTATION_UNKNOWN, 270))
        assertEquals(90, snapDeviceOrientation(-1, 90))
    }

    @Test
    fun hysteresisPreventsFlappingNearDiagonals() {
        assertEquals(0, snapDeviceOrientation(59, 0))
        assertEquals(90, snapDeviceOrientation(60, 0))
        assertEquals(0, snapDeviceOrientation(301, 0))
        assertEquals(270, snapDeviceOrientation(300, 0))

        assertEquals(90, snapDeviceOrientation(31, 90))
        assertEquals(0, snapDeviceOrientation(30, 90))
        assertEquals(90, snapDeviceOrientation(149, 90))
        assertEquals(180, snapDeviceOrientation(150, 90))
    }

    @Test
    fun backCameraFrameRotationAcrossAllPostures() {
        // Pixel 5 back camera: sensorOrientation = 90.
        assertEquals(90, frameRotation(90, isFront = false, deviceOrientationCw = 0))
        assertEquals(180, frameRotation(90, isFront = false, deviceOrientationCw = 90))
        assertEquals(270, frameRotation(90, isFront = false, deviceOrientationCw = 180))
        assertEquals(0, frameRotation(90, isFront = false, deviceOrientationCw = 270))
    }

    @Test
    fun frontCameraFrameRotationAcrossAllPostures() {
        // Pixel 5 front camera: sensorOrientation = 270.
        assertEquals(270, frameRotation(270, isFront = true, deviceOrientationCw = 0))
        assertEquals(180, frameRotation(270, isFront = true, deviceOrientationCw = 90))
        assertEquals(90, frameRotation(270, isFront = true, deviceOrientationCw = 180))
        assertEquals(0, frameRotation(270, isFront = true, deviceOrientationCw = 270))
    }

    @Test
    fun displayRotationFallbackMatchesCamera2SessionFormula() {
        val displayRotations = listOf(
            Surface.ROTATION_0 to 0,
            Surface.ROTATION_90 to 90,
            Surface.ROTATION_180 to 180,
            Surface.ROTATION_270 to 270,
        )
        for ((surfaceRot, displayDeg) in displayRotations) {
            val cw = displayRotationToCw(surfaceRot)
            assertEquals((90 - displayDeg + 360) % 360, frameRotation(90, isFront = false, cw))
            assertEquals((270 + displayDeg) % 360, frameRotation(270, isFront = true, cw))
        }
    }
}
