package app.plainoss.suntracker.core

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class FormatTest {
    @AfterTest
    fun restoreEnglish() {
        Format.labels = FormatLabels()
    }

    @Test
    fun englishDurations() {
        assertEquals("8 h 49 min", Format.duration(8 * 3_600_000L + 49 * 60_000L))
        assertEquals("8 h", Format.duration(8 * 3_600_000L))
        assertEquals("49 min", Format.duration(49 * 60_000L))
        assertEquals("+2 min 3 s", Format.signedDelta(123_000L))
        assertEquals("−58 s", Format.signedDelta(-58_000L))
    }

    @Test
    fun unitPatternsControlSpacing() {
        Format.labels = FormatLabels(hours = "%1\$d時間", minutes = "%1\$d分", seconds = "%1\$d秒")
        assertEquals("8時間 49分", Format.duration(8 * 3_600_000L + 49 * 60_000L))
        assertEquals("+2分 3秒", Format.signedDelta(123_000L))
    }

    @Test
    fun translatedCompassPointsReachCoordinates() {
        val german = listOf("N", "NNO", "NO", "ONO", "O", "OSO", "SO", "SSO", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
        Format.labels = FormatLabels(compass16 = german)
        assertEquals("O", Format.compass(90.0))
        assertEquals("1.0000° N, 2.0000° O", Format.coordinates(1.0, 2.0))
        assertEquals("1.0000° S, 2.0000° W", Format.coordinates(-1.0, -2.0))
    }

    @Test
    fun rejectsPatternsWithoutNumber() {
        assertFailsWith<IllegalArgumentException> { FormatLabels(hours = "h") }
    }
}
