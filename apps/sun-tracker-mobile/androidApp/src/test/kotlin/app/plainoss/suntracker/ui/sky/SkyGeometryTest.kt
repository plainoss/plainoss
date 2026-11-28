package app.plainoss.suntracker.ui.sky

import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place
import kotlinx.datetime.LocalDate
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SkyGeometryTest {
    private val munich = Place("Munich", "", GeoPoint(48.1374, 11.5755), "Europe/Berlin")
    private val tromso = Place("Tromsø", "", GeoPoint(69.6492, 18.9553), "Europe/Oslo")
    private val sydney = Place("Sydney", "", GeoPoint(-33.8568, 151.2153), "Australia/Sydney")

    private val frame = SkyFrame(width = 1000f, top = 100f, horizon = 500f, centreAzimuth = 180.0, fieldDegrees = 240.0, altitudeScale = 40.0)

    private fun track(place: Place, date: LocalDate) =
        SunTrack.forDay(SunCalendar.sunDay(date, place.point.latitude, place.point.longitude, place.zoneId), place.point.latitude, place.point.longitude)

    private fun frameFor(place: Place, date: LocalDate) = SkyFrame.forTrack(track(place, date), place.point.latitude, 1000f, 100f, 500f)

    @Test
    fun relativeAzimuthWrapsIntoHalfOpenRange() {
        assertEquals(-20.0, relativeAzimuth(350.0, 10.0), 1e-9)
        assertEquals(20.0, relativeAzimuth(10.0, 350.0), 1e-9)
        assertEquals(0.0, relativeAzimuth(180.0, 180.0), 1e-9)
        assertEquals(-180.0, relativeAzimuth(0.0, 180.0), 1e-9)
    }

    @Test
    fun viewFacesTheEquator() {
        assertEquals(180.0, equatorFacingAzimuth(48.0))
        assertEquals(0.0, equatorFacingAzimuth(-33.0))
    }

    @Test
    fun azimuthMapsLinearlyAcrossTheField() {
        assertEquals(500f, frame.x(180.0), 1e-3f)
        assertEquals(1000f, frame.x(300.0), 1e-3f)
        assertEquals(0f, frame.x(60.0), 1e-3f)
        assertTrue(frame.isInField(70.0))
        assertTrue(!frame.isInField(0.0))
    }

    @Test
    fun altitudeMapsFromHorizonToTop() {
        assertEquals(500f, frame.y(0.0), 1e-3f)
        assertEquals(100f, frame.y(40.0), 1e-3f)
        assertEquals(700f, frame.y(-20.0), 1e-3f)
    }

    @Test
    fun lowArcsAreStretchedOnlyUpToTheMinimumScale() {
        assertEquals(SkyFrame.MIN_ALTITUDE_SCALE, SkyFrame.altitudeScale(5.0))
        assertEquals(SkyFrame.MIN_ALTITUDE_SCALE, SkyFrame.altitudeScale(-3.0))
        assertEquals(64.0 * SkyFrame.ALTITUDE_HEADROOM, SkyFrame.altitudeScale(64.0), 1e-9)
        assertEquals(90.0, SkyFrame.altitudeScale(80.0))
    }

    @Test
    fun fieldWidensForSummerArcsAndStaysNominalInWinter() {
        assertEquals(SkyFrame.NOMINAL_FIELD, frameFor(munich, LocalDate(2026, 12, 21)).fieldDegrees)
        val june = frameFor(munich, LocalDate(2026, 6, 21)).fieldDegrees
        assertTrue(june > SkyFrame.NOMINAL_FIELD && june < SkyFrame.MAX_FIELD, "June field $june")
        assertEquals(SkyFrame.MAX_FIELD, frameFor(tromso, LocalDate(2026, 6, 21)).fieldDegrees)
        assertEquals(SkyFrame.NOMINAL_FIELD, frameFor(tromso, LocalDate(2026, 12, 15)).fieldDegrees)
    }

    @Test
    fun southernHemisphereArcPeaksNearTheMiddle() {
        val date = LocalDate(2026, 12, 21)
        val f = frameFor(sydney, date)
        assertEquals(0.0, f.centreAzimuth)
        val noon = track(sydney, date).samples.maxBy { it.altitude }
        assertTrue(abs(f.x(noon.azimuth) - 500f) < 150f, "noon x ${f.x(noon.azimuth)}")
    }

    @Test
    fun winterArcSplitsAtTheHorizonAndStaysJoined() {
        val date = LocalDate(2026, 11, 28)
        val segments = arcSegments(track(munich, date), frameFor(munich, date))
        assertEquals(listOf(false, true, false), segments.map { it.aboveHorizon })
        val day = segments[1]
        assertEquals(500f, day.points.first().y, 1e-2f)
        assertEquals(500f, day.points.last().y, 1e-2f)
        assertEquals(segments[0].points.last(), day.points.first())
        assertEquals(day.points.last(), segments[2].points.first())
    }

    @Test
    fun midnightSunArcBreaksWhereItPassesBehindTheViewer() {
        val date = LocalDate(2026, 6, 21)
        val segments = arcSegments(track(tromso, date), frameFor(tromso, date))
        assertTrue(segments.size >= 2)
        assertTrue(segments.all { it.aboveHorizon })
        segments.forEach { s -> s.points.zipWithNext().forEach { (a, b) -> assertTrue(abs(a.x - b.x) < 500f) } }
    }

    @Test
    fun polarNightArcIsEntirelyBelowTheHorizon() {
        val date = LocalDate(2026, 12, 15)
        val segments = arcSegments(track(tromso, date), frameFor(tromso, date))
        assertTrue(segments.isNotEmpty() && segments.none { it.aboveHorizon })
    }

    @Test
    fun tapSnapsToTheInterpolatedNearestTime() {
        val segments = listOf(ArcSegment(listOf(ArcPoint(0, 0f, 0f), ArcPoint(1_000, 100f, 0f), ArcPoint(2_000, 200f, 100f)), true))
        assertEquals(500L, nearestArcTime(segments, 50f, 10f, maxDistance = 40f, visibleBottom = 1_000f))
        assertEquals(1_000L, nearestArcTime(segments, 100f, -20f, maxDistance = 40f, visibleBottom = 1_000f))
        assertNull(nearestArcTime(segments, 50f, -100f, maxDistance = 40f, visibleBottom = 1_000f))
    }

    @Test
    fun tapIgnoresArcPiecesHiddenUnderTheControls() {
        val segments = listOf(ArcSegment(listOf(ArcPoint(0, 0f, 600f), ArcPoint(1_000, 100f, 600f)), false))
        assertNull(nearestArcTime(segments, 50f, 600f, maxDistance = 40f, visibleBottom = 500f))
    }

    @Test
    fun describesTheSunForScreenReaders() {
        assertEquals("south-southwest", compassName(202.5))
        assertEquals("Sun at 14° altitude, south-southwest, golden hour", skyDescription(14.2, 202.5, "Golden hour"))
        assertEquals("Sun 13° below the horizon, north, nautical twilight", skyDescription(-12.6, 359.0, "Nautical twilight"))
    }
}
