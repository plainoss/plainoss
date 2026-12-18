package app.plainoss.suntracker.core

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SunPositionTest {
    private fun utc(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        LocalDateTime(y, mo, d, h, mi).toInstant(TimeZone.UTC).toEpochMilliseconds()

    @Test
    fun munichNoonInLateNovemberMatchesNoaa() {
        // Solar noon is ≈ 11:01 UTC (lon 11.58° → −46 min, equation of time +12 min), so at
        // 11:00 UTC the sun is just east of due south. Noon altitude = 90 − 48.14 + δ(−21.35) ≈ 20.5°.
        val p = SolarCalculator.position(utc(2026, 11, 28, 11, 0), 48.1374, 11.5755)
        assertEquals(179.6, p.azimuth, 0.5)
        assertEquals(20.5, p.altitude, 0.2)
        assertEquals(-21.3, p.declination, 0.2)
    }

    @Test
    fun refractionLiftsTheSunNearTheHorizon() {
        val p = SolarCalculator.position(utc(2026, 6, 21, 3, 14), 48.1374, 11.5755)
        assertTrue(p.altitude > p.geometricAltitude)
        assertEquals(0.5, p.altitude - p.geometricAltitude, 0.15)
    }

    @Test
    fun equinoxSunIsOverheadAtTheEquatorAtSolarNoon() {
        val p = SolarCalculator.position(utc(2026, 3, 20, 12, 7), 0.0, 0.0)
        assertEquals(90.0, p.altitude, 0.6)
    }

    @Test
    fun shadowOfFortyFiveDegreeSunEqualsHeight() {
        val sun = SunPosition(azimuth = 135.0, altitude = 45.0, geometricAltitude = 45.0, declination = 0.0, equationOfTimeMinutes = 0.0)
        val s = Shadow.of(3.0, sun)!!
        assertEquals(3.0, s.length, 1e-9)
        assertEquals(315.0, s.azimuth, 1e-9)
    }

    @Test
    fun noShadowWhenSunIsDown() {
        val sun = SunPosition(azimuth = 270.0, altitude = -2.0, geometricAltitude = -2.4, declination = 0.0, equationOfTimeMinutes = 0.0)
        assertNull(Shadow.of(2.0, sun))
        assertFailsWith<IllegalArgumentException> { Shadow.of(-1.0, sun) }
    }

    @Test
    fun shadowSweepOnlyContainsDaytimeShadowsWithinCap() {
        val day = SunCalendar.sunDay(kotlinx.datetime.LocalDate(2026, 11, 28), 48.1374, 11.5755, "Europe/Berlin")
        val sweep = ShadowSweep.sample(day, 48.1374, 11.5755, poleHeight = 2.0)
        assertTrue(sweep.isNotEmpty())
        assertTrue(sweep.all { it.shadow.length <= 24.0 && it.epochMillis in day.sunrise!!..day.sunset!! })
        val shortest = sweep.minBy { it.shadow.length }
        val fromNorth = minOf(shortest.shadow.azimuth, 360.0 - shortest.shadow.azimuth)
        assertTrue(fromNorth < 10.0, "midday shadow should point north, was ${shortest.shadow.azimuth}")
    }

    @Test
    fun phaseOfAltitude() {
        assertEquals(SunPhase.Night, SunPhase.of(-30.0))
        assertEquals(SunPhase.AstronomicalTwilight, SunPhase.of(-15.0))
        assertEquals(SunPhase.NauticalTwilight, SunPhase.of(-8.0))
        assertEquals(SunPhase.BlueHour, SunPhase.of(-5.0))
        assertEquals(SunPhase.GoldenHour, SunPhase.of(2.0))
        assertEquals(SunPhase.Daylight, SunPhase.of(30.0))
    }

    @Test
    fun formatting() {
        assertEquals("N", Format.compass(359.0))
        assertEquals("SSW", Format.compass(200.0))
        assertEquals("8 h 49 min", Format.duration((8 * 60 + 49) * 60_000L))
        assertEquals("45 min", Format.duration(45 * 60_000L))
        assertEquals("−2 min 3 s", Format.signedDelta(-123_000L))
        assertEquals("20.0°", Format.degrees(19.96))
        assertEquals("-0.5°", Format.degrees(-0.46))
        assertEquals("0.0°", Format.degrees(-0.01))
        assertEquals("186°", Format.degrees(186.4, 0))
        assertEquals("48.1374° N, 11.5755° E", Format.coordinates(48.1374, 11.5755))
        assertEquals("33.8568° S, 151.2153° E", Format.coordinates(-33.8568, 151.2153))
        assertEquals("0.0000° N, 0.0000° E", Format.coordinates(0.0, 0.0))
        assertEquals("2.50 m", Format.length(2.5, LengthUnit.Meters))
        assertEquals("8.20 ft", Format.length(2.5, LengthUnit.Feet))
        assertEquals("123 m", Format.length(123.4, LengthUnit.Meters))
        assertEquals(2.5, LengthUnit.Feet.toMeters(LengthUnit.Feet.fromMeters(2.5)), 1e-12)
    }
}
