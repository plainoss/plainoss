package app.plainoss.suntracker.ui.ar

import app.plainoss.suntracker.core.Shadow
import app.plainoss.suntracker.core.SunPosition
import kotlin.math.atan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PoleSceneTest {
    private fun sun(azimuth: Double, altitude: Double) = SunPosition(azimuth, altitude, altitude, 0.0, 0.0)

    @Test
    fun groundPointIsBelowTheHorizonByEyeHeight() {
        val d = GroundPlane.directionTo(east = 0.0, north = 3.0, height = 0.0)
        assertEquals(0.0, d.azimuth, 1e-9)
        assertEquals(-atan(1.5 / 3.0) * DEG, d.altitude, 1e-9)
    }

    @Test
    fun directionUsesCompassAzimuth() {
        assertEquals(90.0, GroundPlane.directionTo(2.0, 0.0, 0.0).azimuth, 1e-9)
        assertEquals(225.0, GroundPlane.directionTo(-1.0, -1.0, 0.0).azimuth, 1e-9)
    }

    @Test
    fun poleRisesFromItsBaseToItsTop() {
        val scene = GroundPlane.pole(anchorAzimuth = 120.0, poleHeight = 2.0, shadow = null)
        assertEquals(120.0, scene.base.azimuth, 1e-9)
        assertEquals(120.0, scene.top.azimuth, 1e-9)
        assertEquals(-26.565, scene.base.altitude, 1e-3)
        assertEquals(atan(0.5 / 3.0) * DEG, scene.top.altitude, 1e-9)
        assertNull(scene.shadowTip)
    }

    @Test
    fun shadowRunsAwayFromTheSunOnTheGround() {
        // Sun due south at 45°: a 2 m pole casts a 2 m shadow due north.
        val shadow = Shadow.of(2.0, sun(180.0, 45.0))
        val scene = GroundPlane.pole(anchorAzimuth = 0.0, poleHeight = 2.0, shadow = shadow)
        val tip = scene.shadowTip!!
        assertEquals(0.0, tip.azimuth, 1e-9)
        assertEquals(-atan(1.5 / 5.0) * DEG, tip.altitude, 1e-9)
        assertFalse(scene.shadowClipped)
    }

    @Test
    fun sidewaysShadowEndsOffTheLineOfSight() {
        // Sun in the west: the shadow of a pole due north points east.
        val scene = GroundPlane.pole(0.0, 2.0, Shadow.of(2.0, sun(270.0, 45.0)))
        val tip = scene.shadowTip!!
        assertEquals(atan(2.0 / 3.0) * DEG, tip.azimuth, 1e-9)
    }

    @Test
    fun veryLongShadowsAreClipped() {
        val scene = GroundPlane.pole(0.0, 2.0, Shadow.of(2.0, sun(180.0, 1.0)), maxShadowLength = 25.0)
        assertTrue(scene.shadowClipped)
        assertEquals(-atan(1.5 / 28.0) * DEG, scene.shadowTip!!.altitude, 1e-9)
    }
}
