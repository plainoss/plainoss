package app.plainoss.suntracker.ui.ar

import app.plainoss.suntracker.sky.CameraPose
import app.plainoss.suntracker.sky.SkyProjection
import app.plainoss.suntracker.sky.Vec3
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals

/** Row-major rotation matrix whose columns are the device x, y and z axes in world coordinates. */
internal fun deviceAxes(x: Vec3, y: Vec3, z: Vec3) = doubleArrayOf(x.x, y.x, z.x, x.y, y.y, z.y, x.z, y.z, z.z)

internal fun assertVec(expected: Vec3, actual: Vec3, tolerance: Double = 1e-9) {
    assertEquals(expected.x, actual.x, tolerance, "x of $actual")
    assertEquals(expected.y, actual.y, tolerance, "y of $actual")
    assertEquals(expected.z, actual.z, tolerance, "z of $actual")
}

private val EAST = Vec3(1.0, 0.0, 0.0)
private val WEST = Vec3(-1.0, 0.0, 0.0)
private val NORTH = Vec3(0.0, 1.0, 0.0)
private val SOUTH = Vec3(0.0, -1.0, 0.0)
private val UP = Vec3(0.0, 0.0, 1.0)
private val DOWN = Vec3(0.0, 0.0, -1.0)

class PoseMathTest {
    @Test
    fun uprightPortraitFacingEastLooksEast() {
        // Screen faces west towards the user, top of the phone up, so its right side points south.
        val pose = PoseMath.cameraPose(deviceAxes(x = SOUTH, y = UP, z = WEST), displayRotation = 0, declinationDegrees = 0.0)
        assertVec(EAST, pose.forward)
        assertVec(SOUTH, pose.right)
        assertVec(UP, pose.up)
        assertEquals(90.0, PoseMath.heading(pose), 1e-9)
        assertEquals(0.0, PoseMath.pitch(pose), 1e-9)
    }

    @Test
    fun phoneFlatOnTableLooksStraightDown() {
        val identity = deviceAxes(EAST, NORTH, UP)
        val pose = PoseMath.cameraPose(identity, 0, 0.0)
        assertVec(DOWN, pose.forward)
        assertEquals(-90.0, PoseMath.pitch(pose), 1e-9)
        // Looking straight down, the top of the screen (north) decides the heading.
        assertEquals(0.0, PoseMath.heading(pose), 1e-9)
    }

    @Test
    fun landscapeTurnedCounterClockwiseRemapsAxes() {
        // ROTATION_90: device top points west, its right side up, screen towards the user (south).
        val pose = PoseMath.cameraPose(deviceAxes(x = UP, y = WEST, z = SOUTH), displayRotation = 1, declinationDegrees = 0.0)
        assertVec(NORTH, pose.forward)
        assertVec(EAST, pose.right)
        assertVec(UP, pose.up)
    }

    @Test
    fun upsideDownPortraitRemapsAxes() {
        val pose = PoseMath.cameraPose(deviceAxes(x = WEST, y = DOWN, z = SOUTH), displayRotation = 2, declinationDegrees = 0.0)
        assertVec(NORTH, pose.forward)
        assertVec(EAST, pose.right)
        assertVec(UP, pose.up)
    }

    @Test
    fun landscapeTurnedClockwiseRemapsAxes() {
        val pose = PoseMath.cameraPose(deviceAxes(x = DOWN, y = EAST, z = SOUTH), displayRotation = 3, declinationDegrees = 0.0)
        assertVec(NORTH, pose.forward)
        assertVec(EAST, pose.right)
        assertVec(UP, pose.up)
    }

    @Test
    fun eastDeclinationTurnsMagneticNorthClockwise() {
        // Facing magnetic north where the compass points 10° east of true north.
        val pose = PoseMath.cameraPose(deviceAxes(x = EAST, y = UP, z = SOUTH), 0, declinationDegrees = 10.0)
        assertEquals(10.0, PoseMath.heading(pose), 1e-9)
        assertEquals(1.0, sqrt(pose.forward.dot(pose.forward)), 1e-12)
        assertEquals(0.0, pose.forward.dot(pose.right), 1e-12)
    }

    @Test
    fun westDeclinationTurnsCounterClockwise() {
        val v = PoseMath.toTrueNorth(Vec3.fromHorizontal(90.0, 20.0), declinationDegrees = -15.0)
        val expected = Vec3.fromHorizontal(75.0, 20.0)
        assertVec(expected, v, 1e-12)
    }

    @Test
    fun sunStraightAheadProjectsToScreenCentre() {
        val pose = CameraPose.fromHeadingPitch(heading = 135.0, pitch = 30.0, roll = 12.0)
        val p = SkyProjection(1080.0, 1920.0, 65.0).project(pose, 135.0, 30.0)
        assertEquals(540.0, p.x, 1e-6)
        assertEquals(960.0, p.y, 1e-6)
    }

    @Test
    fun sensorPoseAgreesWithSharedHeadingPitchPose() {
        // Upright facing east, then the same pose from the shared helper.
        val sensor = PoseMath.cameraPose(deviceAxes(x = SOUTH, y = UP, z = WEST), 0, 0.0)
        val shared = CameraPose.fromHeadingPitch(90.0, 0.0)
        assertVec(shared.forward, sensor.forward)
        assertVec(shared.right, sensor.right)
        assertVec(shared.up, sensor.up)
    }

    @Test
    fun wrapsAngles() {
        assertEquals(-170.0, wrap180(190.0), 1e-12)
        assertEquals(170.0, wrap180(-190.0), 1e-12)
        assertEquals(350.0, wrap360(-10.0), 1e-12)
    }
}
