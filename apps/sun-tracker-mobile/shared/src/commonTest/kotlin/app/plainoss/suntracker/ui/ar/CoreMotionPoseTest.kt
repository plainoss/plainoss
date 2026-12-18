package app.plainoss.suntracker.ui.ar

import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Core Motion attitude matrices (rows = device axes in the X-north, Y-west, Z-up reference frame)
 * turned into camera poses via [PoseMath.coreMotionEnuRotation].
 */
class CoreMotionPoseTest {
    private fun pose(vararg rows: Double) = PoseMath.cameraPose(
        PoseMath.coreMotionEnuRotation(rows[0], rows[1], rows[2], rows[3], rows[4], rows[5], rows[6], rows[7], rows[8]),
        displayRotation = 0,
        declinationDegrees = 0.0,
    )

    @Test
    fun flatOnTableWithTopToNorthIsIdentity() {
        // Device x = east, y = north, z = up.
        val r = PoseMath.coreMotionEnuRotation(0.0, -1.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0)
        val identity = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)
        identity.indices.forEach { assertEquals(identity[it], r[it], 1e-9) }
    }

    @Test
    fun uprightCameraFacingNorth() {
        // Device x = east, y = up, z (towards the user) = south.
        val p = pose(0.0, -1.0, 0.0, 0.0, 0.0, 1.0, -1.0, 0.0, 0.0)
        assertEquals(0.0, PoseMath.heading(p), 1e-6)
        assertEquals(0.0, PoseMath.pitch(p), 1e-6)
    }

    @Test
    fun uprightCameraFacingEast() {
        // Device x = south, y = up, z (towards the user) = west.
        val p = pose(-1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 1.0, 0.0)
        assertEquals(90.0, PoseMath.heading(p), 1e-6)
    }

    @Test
    fun cameraTiltedUpFortyFiveDegreesTowardsNorth() {
        val s = sqrt(0.5)
        // Device x = east; y = up-and-south; z (towards the user) = south-and-down.
        val p = pose(0.0, -1.0, 0.0, -s, 0.0, s, -s, 0.0, -s)
        assertEquals(0.0, PoseMath.heading(p), 1e-6)
        assertEquals(45.0, PoseMath.pitch(p), 1e-6)
    }

    @Test
    fun detectsConventionAndHandlesDeviceToRefMatrix() {
        // Upright facing North in dev->ref convention:
        // CMRotationMatrix = [[0, 0, -1], [-1, 0, 0], [0, 1, 0]], gravity = (0, -1, 0).
        val devToRefPose = PoseMath.cameraPose(
            PoseMath.enuFromDeviceToRef(0.0, 0.0, -1.0, -1.0, 0.0, 0.0, 0.0, 1.0, 0.0),
            displayRotation = 0,
            declinationDegrees = 0.0,
        )
        assertEquals(0.0, PoseMath.heading(devToRefPose), 1e-6)
        assertEquals(0.0, PoseMath.pitch(devToRefPose), 1e-6)

        // With gravity (0, -1, 0):
        // devToRef matrix has row3 = (0, 1, 0), col3 = (-1, 0, 0) => row3DotUp = 1.0, col3DotUp = 0.0 => true
        assertEquals(
            true,
            PoseMath.detectDeviceToRef(m13 = -1.0, m23 = 0.0, m31 = 0.0, m32 = 1.0, m33 = 0.0, gx = 0.0, gy = -1.0, gz = 0.0),
        )
        // Transposed (ref->dev) has row3 = (-1, 0, 0), col3 = (0, 1, 0) => col3DotUp = 1.0, row3DotUp = 0.0 => false
        assertEquals(
            false,
            PoseMath.detectDeviceToRef(m13 = 0.0, m23 = 1.0, m31 = -1.0, m32 = 0.0, m33 = 0.0, gx = 0.0, gy = -1.0, gz = 0.0),
        )
        // Flat phone (gx^2 + gy^2 <= 0.04) cannot distinguish conventions and returns null
        assertNull(
            PoseMath.detectDeviceToRef(m13 = 0.0, m23 = 0.0, m31 = 0.0, m32 = 0.0, m33 = 1.0, gx = 0.0, gy = 0.0, gz = -1.0),
        )
    }
}
