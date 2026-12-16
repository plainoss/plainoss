package app.plainoss.suntracker.ui.ar

import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals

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
}
