package app.plainoss.speedometer.gauge

import app.plainoss.speedometer.core.SpeedUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GaugeTest {
    private fun kmh(v: Double) = SpeedUnit.KMH.toMps(v)

    @Test
    fun laddersPerUnit() {
        assertEquals(listOf(60, 120, 200, 300), GaugeScale.fullScales(SpeedUnit.KMH))
        assertEquals(listOf(40, 80, 120, 200), GaugeScale.fullScales(SpeedUnit.MPH))
        assertEquals(listOf(30, 60, 100, 160), GaugeScale.fullScales(SpeedUnit.KNOTS))
    }

    @Test
    fun picksFromRecentMax() {
        assertEquals(60, GaugeScale.forSpeeds(SpeedUnit.KMH, 0.0).fullScale, "at rest the dial is not 0–300")
        assertEquals(60, GaugeScale.forSpeeds(SpeedUnit.KMH, kmh(54.0)).fullScale)
        assertEquals(120, GaugeScale.forSpeeds(SpeedUnit.KMH, kmh(56.0)).fullScale, "needs 10 % headroom")
        assertEquals(120, GaugeScale.forSpeeds(SpeedUnit.KMH, kmh(100.0)).fullScale)
        assertEquals(200, GaugeScale.forSpeeds(SpeedUnit.KMH, kmh(115.0)).fullScale)
        assertEquals(300, GaugeScale.forSpeeds(SpeedUnit.KMH, kmh(400.0)).fullScale)
        assertEquals(80, GaugeScale.forSpeeds(SpeedUnit.MPH, SpeedUnit.MPH.toMps(65.0)).fullScale)
        assertEquals(30, GaugeScale.forSpeeds(SpeedUnit.KNOTS, SpeedUnit.KNOTS.toMps(12.0)).fullScale)
        assertEquals(120, GaugeScale.forSpeeds(SpeedUnit.KMH, kmh(20.0), limitMps = kmh(80.0)).fullScale, "limit must be on the dial")
    }

    @Test
    fun ticksAndLabels() {
        val s = GaugeScale.of(SpeedUnit.KMH, 120)
        val ticks = s.ticks
        assertEquals(0, ticks.first().value)
        assertEquals(120, ticks.last().value)
        assertEquals(25, ticks.size)
        assertEquals(listOf("0", "20", "40", "60", "80", "100", "120"), ticks.mapNotNull { it.label })
        assertEquals(13, ticks.count { it.major })
        assertTrue(ticks.filter { it.labelled }.all { it.major })
        for (unit in SpeedUnit.entries) {
            for (full in GaugeScale.fullScales(unit)) {
                val labels = GaugeScale.of(unit, full).ticks.count { it.labelled }
                assertTrue(labels in 4..11, "$unit $full has $labels labels")
                assertEquals(full, GaugeScale.of(unit, full).ticks.last().value)
            }
        }
        assertFailsWith<IllegalStateException> { GaugeScale.of(SpeedUnit.KMH, 70) }
    }

    @Test
    fun fractionIsClamped() {
        val s = GaugeScale.of(SpeedUnit.KMH, 120)
        assertEquals(0.5, s.fraction(kmh(60.0)), 1e-9)
        assertEquals(1.0, s.fraction(kmh(200.0)))
        assertEquals(0.0, s.fraction(-1.0))
    }

    @Test
    fun ambientColoursAgainstLimit() {
        val limit = kmh(100.0)
        val scale = GaugeScale.of(SpeedUnit.KMH, 120)
        assertEquals(AmbientPalette.TEAL, AmbientPalette.color(kmh(50.0), limit, scale))
        assertEquals(AmbientPalette.AMBER, AmbientPalette.color(kmh(100.0), limit, scale))
        assertEquals(AmbientPalette.RED, AmbientPalette.color(kmh(110.0), limit, scale))
        assertEquals(AmbientPalette.RED, AmbientPalette.color(kmh(180.0), limit, scale))
        assertEquals(AmbientPalette.MUTED, AmbientPalette.color(null, limit, scale))
        val approaching = AmbientPalette.color(kmh(92.5), limit, scale)
        val red = { c: Int -> (c ushr 16) and 0xFF }
        assertTrue(approaching != AmbientPalette.TEAL && approaching != AmbientPalette.AMBER)
        assertTrue(red(approaching) in red(AmbientPalette.TEAL) + 1 until red(AmbientPalette.AMBER))
        val past = AmbientPalette.color(kmh(105.0), limit, scale)
        assertTrue(past != AmbientPalette.AMBER && past != AmbientPalette.RED)
        assertEquals(0xFFFFB547.toInt(), AmbientPalette.AMBER)
        assertEquals(0xFFFF5A4E.toInt(), AmbientPalette.RED)
    }

    @Test
    fun ambientColoursWithoutLimitNeverTurnRed() {
        val scale = GaugeScale.of(SpeedUnit.KMH, 120)
        assertEquals(AmbientPalette.TEAL, AmbientPalette.color(kmh(30.0), null, scale))
        assertEquals(AmbientPalette.AMBER, AmbientPalette.color(kmh(120.0), null, scale))
        assertEquals(AmbientPalette.AMBER, AmbientPalette.color(kmh(250.0), null, scale))
    }

    @Test
    fun lerpEndsAndAlpha() {
        val a = 0x80102030.toInt()
        val b = 0xFFF0E0D0.toInt()
        assertEquals(a, AmbientPalette.lerp(a, b, 0.0))
        assertEquals(b, AmbientPalette.lerp(a, b, 1.0))
        assertEquals(b, AmbientPalette.lerp(a, b, 7.0))
        assertEquals(0xC0808080.toInt(), AmbientPalette.lerp(a, b, 0.5))
    }
}
