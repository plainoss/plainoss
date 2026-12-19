package app.plainoss.suntracker.ui.map

import app.plainoss.suntracker.resources.*
import app.plainoss.suntracker.core.LengthUnit
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.state.PlaceSource
import app.plainoss.suntracker.state.SunState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

class DayOverlayTest {
    private val munich = Place("Munich", "Bavaria", GeoPoint(48.1374, 11.5755), "Europe/Berlin")
    private val tromso = Place("Tromsø", "Norway", GeoPoint(69.6492, 18.9553), "Europe/Oslo")

    private fun state(place: Place, date: LocalDate, hour: Int, pole: Double = 2.0) = SunState(
        place = place,
        placeSource = PlaceSource.Saved,
        epochMillis = LocalDateTime(date.year, date.month, date.day, hour, 0).toInstant(TimeZone.of(place.zoneId)).toEpochMilliseconds(),
        followNow = false,
        poleHeightMeters = pole,
        unit = LengthUnit.Meters,
    )

    @Test
    fun winterDayInMunich() {
        val s = state(munich, LocalDate(2026, 12, 21), 12)
        val day = DayOverlay.of(s)
        val rise = assertNotNull(day.sunrise)
        val set = assertNotNull(day.sunset)
        assertTrue(rise.azimuth in 120.0..130.0, "sunrise azimuth ${rise.azimuth}")
        assertTrue(set.azimuth in 230.0..240.0, "sunset azimuth ${set.azimuth}")
        assertEquals(SunCalendar.formatTime(rise.epochMillis, munich.zoneId), rise.time)
        // One continuous run from blue hour to blue hour, rising to about 18.5° at noon.
        assertEquals(1, day.path.size)
        assertEquals(18.5, day.maxAltitude, 0.6)
        assertTrue(day.minAltitude < 0)
    }

    @Test
    fun sweepHasHourlyTipsWithLocalHours() {
        val day = DayOverlay.of(state(munich, LocalDate(2026, 6, 21), 12))
        assertTrue(day.sweep.size >= 12, "sweep ${day.sweep.size}")
        assertTrue(day.sweep.any { it.hourLabel == "13" })
        // Midday shadows point roughly north and are shorter than the pole is tall.
        val noonish = day.sweep.first { it.hourLabel == "13" }
        assertTrue(noonish.azimuth > 330 || noonish.azimuth < 30, "azimuth ${noonish.azimuth}")
        assertTrue(noonish.length < 2.0)
        assertTrue(day.sweep.all { it.length <= 24.0 })
    }

    @Test
    fun polarNightHasNoSunriseNorSweep() {
        val day = DayOverlay.of(state(tromso, LocalDate(2026, 12, 21), 12))
        assertNull(day.sunrise)
        assertNull(day.sunset)
        assertTrue(day.sweep.isEmpty())
    }

    @Test
    fun summaryNamesBearingsAndShadow() {
        val s = state(munich, LocalDate(2026, 12, 21), 12)
        assertEquals(Res.string.map_overlay_summary, DayOverlay.summaryRes(s, DayOverlay.of(s)))
        assertEquals(0, MapGeometry.windIndex(s.shadow!!.azimuth)) // north
    }

    @Test
    fun summaryAtNight() {
        val s = state(munich, LocalDate(2026, 12, 21), 22)
        assertEquals(Res.string.map_overlay_summary_night, DayOverlay.summaryRes(s, DayOverlay.of(s)))
    }

    @Test
    fun summaryInPolarNight() {
        val s = state(tromso, LocalDate(2026, 12, 21), 12)
        assertEquals(Res.string.map_overlay_summary_no_events_night, DayOverlay.summaryRes(s, DayOverlay.of(s)))
    }

    @Test
    fun fitLengthStaysUseful() {
        // A short 2 m pole shadow still fits a street-scale view.
        val noon = state(munich, LocalDate(2026, 6, 21), 13)
        assertNotNull(noon.shadow)
        assertEquals(DayOverlay.MIN_FIT_METERS, DayOverlay.fitLength(noon), 1e-9)
        assertEquals(DayOverlay.MIN_FIT_METERS, DayOverlay.fitLength(state(munich, LocalDate(2026, 12, 21), 22)), 1e-9)
        // A tall pole fits its (capped) shadow.
        val tall = state(munich, LocalDate(2026, 12, 21), 16).copy(poleHeightMeters = 20.0)
        assertEquals(80.0, DayOverlay.fitLength(tall), 1e-9)
    }
}
