package app.plainoss.speedometer.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UnitsTest {
    private val hundredKmh = 27.7778

    @Test
    fun convertsReferenceSpeed() {
        assertEquals("100.0", Units.fixed(SpeedUnit.KMH.fromMps(hundredKmh), 1))
        assertEquals("62.14", Units.fixed(SpeedUnit.MPH.fromMps(hundredKmh), 2))
        assertEquals("54.00", Units.fixed(SpeedUnit.KNOTS.fromMps(hundredKmh), 2))
        assertEquals(100, SpeedUnit.KMH.display(hundredKmh))
        assertEquals(62, SpeedUnit.MPH.display(hundredKmh))
        assertEquals(54, SpeedUnit.KNOTS.display(hundredKmh))
    }

    @Test
    fun convertsBothWays() {
        for (unit in SpeedUnit.entries) {
            assertEquals(42.0, unit.fromMps(unit.toMps(42.0)), 1e-9)
        }
        assertEquals(0.44704, SpeedUnit.MPH.toMps(1.0), 1e-12)
        assertEquals(1852.0 / 3600.0, SpeedUnit.KNOTS.toMps(1.0), 1e-12)
    }

    @Test
    fun displayRoundsHalfUpAndNeverNegative() {
        assertEquals(50, SpeedUnit.KMH.display(SpeedUnit.KMH.toMps(49.5)))
        assertEquals(49, SpeedUnit.KMH.display(SpeedUnit.KMH.toMps(49.49)))
        assertEquals(0, SpeedUnit.KMH.display(-3.0))
        assertEquals(0, SpeedUnit.MPH.display(0.0))
    }

    @Test
    fun defaultUnitByCountry() {
        for (cc in listOf("US", "gb", " LR ", "MM", "PR")) assertEquals(SpeedUnit.MPH, defaultSpeedUnit(cc), cc)
        for (cc in listOf("DE", "FR", "CA", "AU", "IE", "", null)) assertEquals(SpeedUnit.KMH, defaultSpeedUnit(cc), "$cc")
    }

    @Test
    fun unitChipCycles() {
        assertEquals(SpeedUnit.MPH, SpeedUnit.KMH.next())
        assertEquals(SpeedUnit.KNOTS, SpeedUnit.MPH.next())
        assertEquals(SpeedUnit.KMH, SpeedUnit.KNOTS.next())
        assertEquals(DistanceUnit.Miles, SpeedUnit.MPH.distanceUnit)
        assertEquals(DistanceUnit.NauticalMiles, SpeedUnit.KNOTS.distanceUnit)
        assertEquals(LengthUnit.Feet, SpeedUnit.MPH.altitudeUnit)
    }

    @Test
    fun distanceDecimalsFollowMagnitude() {
        assertEquals(DisplayValue(0.0, 2), Units.distance(0.0, DistanceUnit.Kilometers))
        assertEquals("1.23", Units.distance(1_234.0, DistanceUnit.Kilometers).text)
        assertEquals("9.99", Units.distance(9_999.9, DistanceUnit.Kilometers).text)
        assertEquals("12.3", Units.distance(12_345.0, DistanceUnit.Kilometers).text)
        assertEquals("999.9", Units.distance(999_999.0, DistanceUnit.Kilometers).text)
        assertEquals("1234", Units.distance(1_234_567.0, DistanceUnit.Kilometers).text)
        assertEquals("1.00", Units.distance(1_609.344, DistanceUnit.Miles).text)
        assertEquals("1.00", Units.distance(1_852.0, DistanceUnit.NauticalMiles).text)
        assertEquals("0.00", Units.distance(-5.0, DistanceUnit.Kilometers).text)
    }

    @Test
    fun altitudeAndDurations() {
        assertEquals(1640, Units.altitude(500.0, LengthUnit.Feet))
        assertEquals(500, Units.altitude(500.2, LengthUnit.Meters))
        assertEquals(Hms(1, 2, 3), Units.hms(3_723_400L))
        assertEquals(Hms(0, 0, 59), Units.hms(59_999L))
    }

    @Test
    fun limitSnapsToWholeUnitsWithinRange() {
        assertEquals(50, Units.limitInUnit(Units.snapLimit(49.6, SpeedUnit.KMH), SpeedUnit.KMH))
        assertEquals(5, Units.limitInUnit(Units.snapLimit(1.0, SpeedUnit.KMH), SpeedUnit.KMH))
        assertEquals(200, Units.limitInUnit(Units.snapLimit(260.0, SpeedUnit.MPH), SpeedUnit.MPH))
        assertEquals(30, Units.limitInUnit(Units.stepLimit(null, SpeedUnit.MPH, 1), SpeedUnit.MPH))
        val fifty = SpeedUnit.KMH.toMps(50.0)
        assertEquals(49, Units.limitInUnit(Units.stepLimit(fifty, SpeedUnit.KMH, -1), SpeedUnit.KMH))
        assertEquals(55, Units.limitInUnit(Units.stepLimit(fifty, SpeedUnit.KMH, 5), SpeedUnit.KMH))
    }

    @Test
    fun hysteresisIsTheUnitEquivalentOfThreeKmh() {
        val threeKmh = 3 / 3.6
        assertEquals(threeKmh, SpeedUnit.KMH.alertHysteresisMps, 1e-9)
        for (unit in SpeedUnit.entries) {
            assertTrue(abs(unit.fromMps(threeKmh) - unit.alertHysteresis) <= 0.5, unit.name)
        }
    }

    @Test
    fun fixedFormatting() {
        assertEquals("3.14", Units.fixed(3.14159, 2))
        assertEquals("-1.5", Units.fixed(-1.45, 1))
        assertEquals("0.0", Units.fixed(-0.01, 1))
        assertEquals("7", Units.fixed(7.4, 0))
    }
}
