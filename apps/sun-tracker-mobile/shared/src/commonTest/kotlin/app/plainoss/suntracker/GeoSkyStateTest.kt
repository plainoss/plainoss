package app.plainoss.suntracker

import app.plainoss.suntracker.core.LengthUnit
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.geo.TimeZoneResolver
import app.plainoss.suntracker.sky.CameraPose
import app.plainoss.suntracker.sky.SkyPalette
import app.plainoss.suntracker.sky.SkyProjection
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.state.PlaceSource
import app.plainoss.suntracker.state.SunActions
import app.plainoss.suntracker.state.SunState
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GeoSkyStateTest {
    private val munich = Place("Munich", "Bavaria", GeoPoint(48.1374, 11.5755), "Europe/Berlin")
    private val newYork = Place("New York", "NY", GeoPoint(40.7829, -73.9654), "America/New_York")

    @Test
    fun distancesAndDestinations() {
        assertEquals(504_000.0, GeoPoint(48.1374, 11.5755).distanceTo(GeoPoint(52.52, 13.405)), 5_000.0)
        val moved = munich.point.destination(90.0, 1_000.0)
        assertEquals(1_000.0, munich.point.distanceTo(moved), 0.5)
        assertTrue(moved.longitude > munich.point.longitude)
        assertFailsWith<IllegalArgumentException> { GeoPoint(91.0, 0.0) }
    }

    @Test
    fun parsesCoordinates() {
        assertEquals(GeoPoint(48.137, 11.575), GeoPoint.parse(" 48.137, 11.575 "))
        assertEquals(GeoPoint(-33.8, 151.2), GeoPoint.parse("-33.8 151.2"))
        assertNull(GeoPoint.parse("Munich"))
        assertNull(GeoPoint.parse("95, 10"))
    }

    @Test
    fun resolvesTimeZonesOffline() {
        assertEquals("Europe/Berlin", TimeZoneResolver.resolve(munich.point, "DE"))
        assertEquals("America/New_York", TimeZoneResolver.resolve(newYork.point, "US"))
        assertEquals("America/Chicago", TimeZoneResolver.resolve(GeoPoint(41.88, -87.63), "US"))
        assertEquals("America/Los_Angeles", TimeZoneResolver.resolve(GeoPoint(37.77, -122.42), "us"))
        assertEquals("Australia/Sydney", TimeZoneResolver.resolve(GeoPoint(-33.86, 151.21), "AU"))
        assertEquals("Europe/Oslo", TimeZoneResolver.resolve(GeoPoint(69.65, 18.96), "NO"))
        // Without a country the nearest zone may differ in name but must keep the same clock.
        val guessed = TimeZoneResolver.resolve(GeoPoint(69.65, 18.96))
        val july = 1_784_116_800_000L
        assertEquals(SunCalendar.offsetMinutes(july, "Europe/Oslo"), SunCalendar.offsetMinutes(july, guessed))
        val munichGuess = TimeZoneResolver.resolve(munich.point)
        assertEquals(SunCalendar.offsetMinutes(july, "Europe/Berlin"), SunCalendar.offsetMinutes(july, munichGuess))
        assertTrue(TimeZoneResolver.zonesFor("RU").size > 10)
        // Every bundled zone must be known to the platform time zone database.
        TimeZoneResolver.zonesFor("US").forEach { TimeZone.of(it) }
    }

    @Test
    fun projectsSunToScreenCentreWhenLookingAtIt() {
        val projection = SkyProjection(1080.0, 1920.0, verticalFovDegrees = 60.0)
        val pose = CameraPose.fromHeadingPitch(heading = 200.0, pitch = 15.0)
        val p = projection.project(pose, 200.0, 15.0)
        assertEquals(540.0, p.x, 1e-6)
        assertEquals(960.0, p.y, 1e-6)
        val right = projection.project(pose, 210.0, 15.0)
        assertTrue(right.x > 540.0)
        val above = projection.project(pose, 200.0, 25.0)
        assertTrue(above.y < 960.0)
        assertFalse(projection.project(pose, 20.0, 0.0).inFront)
        assertEquals(90.0, projection.directionAngle(pose, 290.0, 15.0), 15.0)
    }

    @Test
    fun skyPaletteDarkensBelowTheHorizon() {
        val day = SkyPalette.forAltitude(40.0)
        val night = SkyPalette.forAltitude(-30.0)
        assertFalse(day.isDark)
        assertTrue(night.isDark)
        assertEquals(1.0, night.starAlpha)
        assertEquals(0xFF808080, SkyPalette.lerp(0xFF000000, 0xFFFFFFFF, 0.5))
    }

    @Test
    fun actionsKeepWallClockWhenChangingPlace() {
        val noonMunich = LocalDateTime(2026, 11, 28, 12, 0).toInstant(TimeZone.of("Europe/Berlin")).toEpochMilliseconds()
        val state = SunState(munich, PlaceSource.Saved, noonMunich, followNow = false, poleHeightMeters = 2.0, unit = LengthUnit.Meters)
        val moved = SunActions.selectPlace(state, newYork, PlaceSource.Search, nowMillis = 0L)
        assertEquals("12:00", moved.timeText())
        assertEquals(LocalDate(2026, 11, 28), moved.date)

        val following = state.copy(followNow = true)
        assertEquals(42L, SunActions.selectPlace(following, newYork, PlaceSource.Search, nowMillis = 42L).epochMillis)
    }

    @Test
    fun actionsScrubDateAndClampPole() {
        val noon = LocalDateTime(2026, 11, 28, 12, 0).toInstant(TimeZone.of("Europe/Berlin")).toEpochMilliseconds()
        val state = SunState(munich, PlaceSource.Saved, noon, followNow = true, poleHeightMeters = 2.0, unit = LengthUnit.Meters)
        val summer = SunActions.selectDate(state, LocalDate(2026, 6, 21))
        assertFalse(summer.followNow)
        assertEquals("12:00", summer.timeText())
        assertEquals(2, SunCalendar.offsetMinutes(summer.epochMillis, "Europe/Berlin") / 60)
        assertEquals(SunState.MAX_POLE_HEIGHT_M, SunActions.setPoleHeight(state, 10_000.0).poleHeightMeters)
        assertEquals(SunState.MIN_POLE_HEIGHT_M, SunActions.setPoleHeight(state, 0.0).poleHeightMeters)
        assertEquals(state, SunActions.tick(state.copy(followNow = false), 5L).copy(followNow = true))
        assertEquals(5L, SunActions.tick(state, 5L).epochMillis)
        assertTrue(SunActions.backToNow(summer, 9L).followNow)
    }
}
