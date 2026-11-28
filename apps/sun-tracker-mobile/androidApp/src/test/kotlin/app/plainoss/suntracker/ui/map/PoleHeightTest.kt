package app.plainoss.suntracker.ui.map

import app.plainoss.suntracker.core.LengthUnit
import app.plainoss.suntracker.state.SunState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PoleHeightTest {
    @Test
    fun sliderEndsMapToTheHeightLimits() {
        assertEquals(0f, PoleHeight.toSlider(SunState.MIN_POLE_HEIGHT_M), 1e-6f)
        assertEquals(1f, PoleHeight.toSlider(SunState.MAX_POLE_HEIGHT_M), 1e-6f)
        assertEquals(SunState.MIN_POLE_HEIGHT_M, PoleHeight.fromSlider(0f, LengthUnit.Meters), 1e-9)
        assertEquals(SunState.MAX_POLE_HEIGHT_M, PoleHeight.fromSlider(1f, LengthUnit.Meters), 1e-9)
    }

    @Test
    fun sliderIsLogarithmic() {
        // Geometric middle of 0.1..500 m is about 7.07 m.
        assertEquals(7.1, PoleHeight.fromSlider(0.5f, LengthUnit.Meters), 1e-9)
    }

    @Test
    fun sliderRoundTripsWithinRounding() {
        listOf(0.3, 1.8, 12.0, 85.0, 240.0).forEach { m ->
            val back = PoleHeight.fromSlider(PoleHeight.toSlider(m), LengthUnit.Meters)
            assertTrue(kotlin.math.abs(back - m) / m < 0.03, "$m -> $back")
        }
    }

    @Test
    fun sliderRoundsInFeetWhenShowingFeet() {
        val meters = PoleHeight.fromSlider(PoleHeight.toSlider(LengthUnit.Feet.toMeters(6.04)), LengthUnit.Feet)
        assertEquals(6.0, LengthUnit.Feet.fromMeters(meters), 1e-9)
    }

    @Test
    fun tidySteps() {
        assertEquals(0.35, PoleHeight.tidy(0.37), 1e-9)
        assertEquals(1.8, PoleHeight.tidy(1.83), 1e-9)
        assertEquals(42.0, PoleHeight.tidy(42.4), 1e-9)
        assertEquals(245.0, PoleHeight.tidy(243.0), 1e-9)
    }

    @Test
    fun formatTrimsZeros() {
        assertEquals("2", PoleHeight.format(2.0, LengthUnit.Meters))
        assertEquals("1.8", PoleHeight.format(1.8, LengthUnit.Meters))
        assertEquals("0.05", PoleHeight.format(0.05, LengthUnit.Meters))
        assertEquals("6.56", PoleHeight.format(2.0, LengthUnit.Feet))
    }

    @Test
    fun parseAcceptsDotsAndCommas() {
        assertEquals(1.8, assertIs<HeightInput.Valid>(PoleHeight.parse(" 1,8 ", LengthUnit.Meters)).meters, 1e-9)
        assertEquals(3.048, assertIs<HeightInput.Valid>(PoleHeight.parse("10", LengthUnit.Feet)).meters, 1e-9)
    }

    @Test
    fun parseRejectsBadInput() {
        assertEquals(HeightInput.Empty, PoleHeight.parse("  ", LengthUnit.Meters))
        assertEquals(HeightInput.NotANumber, PoleHeight.parse("tall", LengthUnit.Meters))
        assertEquals(HeightInput.NotANumber, PoleHeight.parse("NaN", LengthUnit.Meters))
        assertEquals(HeightInput.OutOfRange, PoleHeight.parse("0", LengthUnit.Meters))
        assertEquals(HeightInput.OutOfRange, PoleHeight.parse("501", LengthUnit.Meters))
        assertEquals(HeightInput.OutOfRange, PoleHeight.parse("2000", LengthUnit.Feet))
    }

    @Test
    fun formattedLimitsParseBack() {
        LengthUnit.entries.forEach { unit ->
            listOf(SunState.MIN_POLE_HEIGHT_M, SunState.MAX_POLE_HEIGHT_M).forEach { m ->
                assertIs<HeightInput.Valid>(PoleHeight.parse(PoleHeight.format(m, unit), unit), "$m $unit")
            }
        }
        assertEquals("0.1–500 m", PoleHeight.rangeText(LengthUnit.Meters))
        assertEquals("0.33–1640.42 ft", PoleHeight.rangeText(LengthUnit.Feet))
    }

    @Test
    fun presetsAreInRangeForBothUnits() {
        LengthUnit.entries.forEach { unit ->
            val presets = PoleHeight.presets(unit)
            assertTrue(presets.isNotEmpty())
            presets.forEach { assertTrue(it.meters in SunState.MIN_POLE_HEIGHT_M..SunState.MAX_POLE_HEIGHT_M) }
        }
    }
}
