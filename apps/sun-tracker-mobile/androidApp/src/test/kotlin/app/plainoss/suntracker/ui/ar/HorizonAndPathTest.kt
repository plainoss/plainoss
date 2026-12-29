package app.plainoss.suntracker.ui.ar

import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.sky.CameraPose
import kotlinx.datetime.LocalDate
import kotlin.math.tan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HorizonAndPathTest {
    private val focal = Horizon.focalPx(1920.0, 60.0)

    /** Up component of the camera ray through screen offset (u, v). */
    private fun rayUp(pose: CameraPose, u: Double, v: Double) = u * pose.right.z - v * pose.up.z + focal * pose.forward.z

    @Test
    fun levelCameraHasHorizonThroughTheCentre() {
        val line = Horizon.line(CameraPose.fromHeadingPitch(90.0, 0.0), focal)!!
        assertEquals(0.0, line.pointU, 1e-9)
        assertEquals(0.0, line.pointV, 1e-9)
        assertEquals(-1.0, line.skyV, 1e-9)
    }

    @Test
    fun lookingUpMovesTheHorizonDown() {
        val line = Horizon.line(CameraPose.fromHeadingPitch(0.0, 30.0), focal)!!
        assertEquals(focal * tan(30 * RAD), line.pointV, 1e-6)
    }

    @Test
    fun horizonLineIsLevelEverywhereAndSkyIsOnItsSkySide() {
        val pose = CameraPose.fromHeadingPitch(70.0, 20.0, roll = 25.0)
        val line = Horizon.line(pose, focal)!!
        for (t in listOf(-800.0, 0.0, 650.0)) {
            val u = line.pointU - line.skyV * t
            val v = line.pointV + line.skyU * t
            assertEquals(0.0, rayUp(pose, u, v), 1e-6)
            assertTrue(rayUp(pose, u + line.skyU * 50, v + line.skyV * 50) > 0)
        }
    }

    @Test
    fun noHorizonWhenLookingStraightUp() {
        assertNull(Horizon.line(CameraPose.fromHeadingPitch(0.0, 90.0), focal))
    }

    @Test
    fun pathSamplesTheWholeDayWithHourTicks() {
        val zone = "Europe/Berlin"
        val day = SunCalendar.sunDay(LocalDate(2026, 6, 21), 48.1374, 11.5755, zone)
        val path = SunPath.of(day, 48.1374, 11.5755, zone)
        assertEquals(24 * 12 + 1, path.size)
        assertEquals(24, path.hours.size)
        assertEquals("00:00", path.hours.first().label)
        assertEquals("13:00", path.hours[13].label)
        assertTrue(path.sunrise!!.label.matches(Regex("""\d\d:\d\d""")))
        assertTrue(path.sunset!!.label.matches(Regex("""\d\d:\d\d""")))
        assertEquals(day.noonAltitude, path.altitudes.max(), 0.3)
        assertNotNull(path.azimuths.firstOrNull())
    }

    @Test
    fun polarNightHasNoSunriseMarker() {
        val zone = "Europe/Oslo"
        val day = SunCalendar.sunDay(LocalDate(2026, 12, 21), 69.6492, 18.9553, zone)
        val path = SunPath.of(day, 69.6492, 18.9553, zone)
        assertNull(path.sunrise)
        assertFalse(path.altitudes.any { it > 0 })
    }

    @Test
    fun compassAccuracyRules() {
        assertFalse(CompassAccuracy.isUnreliable(status = 3, headingErrorRadians = 0.1f))
        assertFalse(CompassAccuracy.isUnreliable(status = 2, headingErrorRadians = -1f))
        assertTrue(CompassAccuracy.isUnreliable(status = 1, headingErrorRadians = 0.1f))
        assertTrue(CompassAccuracy.isUnreliable(status = 0, headingErrorRadians = -1f))
        assertTrue(CompassAccuracy.isUnreliable(status = 3, headingErrorRadians = 0.6f))
    }
}
