package app.plainoss.suntracker.ui.ar

import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Row-major rotation by [degrees] about the world up axis combined with a tilt about east. */
private fun rotation(yawDegrees: Double, tiltDegrees: Double = 20.0): DoubleArray {
    val a = yawDegrees * RAD
    val b = tiltDegrees * RAD
    val yaw = doubleArrayOf(cos(a), -sin(a), 0.0, sin(a), cos(a), 0.0, 0.0, 0.0, 1.0)
    val tilt = doubleArrayOf(1.0, 0.0, 0.0, 0.0, cos(b), -sin(b), 0.0, sin(b), cos(b))
    return DoubleArray(9) { i -> (0 until 3).sumOf { k -> yaw[i / 3 * 3 + k] * tilt[k * 3 + i % 3] } }
}

private fun angleBetween(a: DoubleArray, b: DoubleArray) = Quaternion.fromMatrix(a).angleTo(Quaternion.fromMatrix(b))

class PoseSmootherTest {
    @Test
    fun quaternionRoundTripsTheMatrix() {
        for (yaw in listOf(0.0, 37.0, 135.0, 179.0, 250.0)) {
            val m = rotation(yaw, tiltDegrees = 70.0)
            val back = Quaternion.fromMatrix(m).toMatrix()
            m.indices.forEach { assertEquals(m[it], back[it], 1e-9) }
        }
    }

    @Test
    fun firstReadingPassesThrough() {
        val m = rotation(42.0)
        val out = PoseSmoother().update(m)
        assertEquals(0.0, angleBetween(m, out), 1e-6)
    }

    @Test
    fun smallJitterIsDamped() {
        val smoother = PoseSmoother()
        smoother.update(rotation(10.0))
        val out = smoother.update(rotation(10.5))
        val moved = angleBetween(rotation(10.0), out)
        assertTrue(moved < 0.1, "moved $moved° for 0.5° of jitter")
    }

    @Test
    fun deliberateTurnIsFollowedImmediately() {
        val smoother = PoseSmoother()
        smoother.update(rotation(10.0))
        val out = smoother.update(rotation(40.0))
        assertEquals(0.0, angleBetween(rotation(40.0), out), 1e-6)
    }

    @Test
    fun convergesOnAStillTarget() {
        val smoother = PoseSmoother()
        smoother.update(rotation(0.0))
        var out = rotation(0.0)
        repeat(80) { out = smoother.update(rotation(5.0)) }
        assertTrue(angleBetween(rotation(5.0), out) < 0.01)
    }

    @Test
    fun resetForgetsHistory() {
        val smoother = PoseSmoother()
        smoother.update(rotation(0.0))
        smoother.reset()
        val out = smoother.update(rotation(3.0))
        assertEquals(0.0, angleBetween(rotation(3.0), out), 1e-6)
    }

    @Test
    fun slerpTakesTheShortWayAcrossTheWrap() {
        val a = Quaternion.fromMatrix(rotation(170.0))
        val b = Quaternion.fromMatrix(rotation(-170.0))
        val mid = a.slerp(b, 0.5).toMatrix()
        assertEquals(0.0, angleBetween(rotation(180.0), mid), 1e-6)
    }

    @Test
    fun suddenMagnetometerJumpExceedingPhysicalGyroStepIsDamped() {
        val smoother = PoseSmoother()
        smoother.update(rotation(10.0), maxPhysicalStepDegrees = 0.2)
        val damped = smoother.update(rotation(55.0), maxPhysicalStepDegrees = 0.2)
        val moved = angleBetween(rotation(10.0), damped)
        assertTrue(moved < 10.0, "expected jump to be damped near minFraction, moved $moved°")
    }

    @Test
    fun genuineFastTurnConsistentWithGyroFollowsImmediately() {
        val smoother = PoseSmoother()
        smoother.update(rotation(10.0), maxPhysicalStepDegrees = 30.0)
        val followed = smoother.update(rotation(40.0), maxPhysicalStepDegrees = 30.0)
        assertEquals(0.0, angleBetween(rotation(40.0), followed), 1e-6)
    }
}
