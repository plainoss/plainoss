package app.plainoss.speedometer.core

import app.plainoss.speedometer.SeededRandom
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpeedAlertTest {
    private val limit = SpeedUnit.KMH.toMps(50.0)
    private fun kmh(v: Double) = SpeedUnit.KMH.toMps(v)

    private fun SpeedAlert.feed(
        speedsKmh: List<Double>,
        startMs: Long = 0,
        unit: SpeedUnit = SpeedUnit.KMH,
        limitMps: Double? = limit,
        vibrate: Boolean = true,
        chime: Boolean = true,
    ): SpeedAlert = speedsKmh.foldIndexed(this) { i, a, v ->
        a.update(startMs + i * 1000L, SpeedUnit.KMH.toMps(v), limitMps, unit, vibrate, chime)
    }

    @Test
    fun triggersAfterTwoSecondsAbove() {
        val a = SpeedAlert().feed(listOf(52.0, 52.0))
        assertFalse(a.over, "only 1 s above")
        val b = a.update(2_000, kmh(52.0), limit, SpeedUnit.KMH, vibrate = true, chime = true)
        assertTrue(b.over)
        assertEquals(2, b.overBy)
        assertEquals(1, b.crossings)
        assertEquals(1, b.vibrations)
        assertEquals(1, b.chimes)
    }

    @Test
    fun atTheLimitIsNotOver() {
        val a = SpeedAlert().feed(List(10) { 50.4 })
        assertFalse(a.over)
        assertEquals(0, a.crossings)
    }

    @Test
    fun noFlappingAroundTheLimit() {
        val rng = SeededRandom(42)
        var a = SpeedAlert().feed(List(3) { 53.0 })
        assertTrue(a.over)
        a = a.feed(List(300) { 50.0 + rng.jitter(1.0) }, startMs = 3_000)
        assertTrue(a.over, "stays over within the hysteresis band")
        assertEquals(1, a.crossings)
        assertEquals(1, a.vibrations)
        assertEquals(1, a.chimes)
    }

    @Test
    fun hoveringBeforeAnyTriggerRaisesAtMostOneAlert() {
        val rng = SeededRandom(3)
        val a = SpeedAlert().feed(List(600) { 50.0 + rng.jitter(1.0) })
        assertTrue(a.crossings <= 1, "crossings ${a.crossings}")
    }

    @Test
    fun clearsBelowLimitMinusHysteresis() {
        val over = SpeedAlert().feed(List(3) { 55.0 })
        assertTrue(over.update(3_000, kmh(47.1), limit, SpeedUnit.KMH, true, true).over)
        val cleared = over.update(3_000, kmh(46.9), limit, SpeedUnit.KMH, true, true)
        assertFalse(cleared.over)
        assertEquals(0, cleared.overBy)
        assertEquals(1, cleared.vibrations, "counters survive clearing")
    }

    @Test
    fun mphUsesTwoMphHysteresis() {
        val mphLimit = SpeedUnit.MPH.toMps(30.0)
        fun step(a: SpeedAlert, t: Long, mph: Double) = a.update(t, SpeedUnit.MPH.toMps(mph), mphLimit, SpeedUnit.MPH, true, false)
        var a = SpeedAlert()
        for (t in 0..2) a = step(a, t * 1000L, 32.0)
        assertTrue(a.over)
        assertTrue(step(a, 3_000, 28.1).over)
        assertFalse(step(a, 3_000, 27.9).over)
    }

    @Test
    fun vibratesOncePerCrossingAndChimesAtMostEveryThirtySeconds() {
        var a = SpeedAlert()
        var t = 0L
        fun drive(kmh: Double, seconds: Int) {
            repeat(seconds) {
                a = a.update(t, SpeedUnit.KMH.toMps(kmh), limit, SpeedUnit.KMH, vibrate = true, chime = true)
                t += 1000
            }
        }
        drive(55.0, 5) // crossing 1 at t=2 s: vibrate + chime
        drive(40.0, 3)
        drive(55.0, 5) // crossing 2 at t=10 s: vibrate, chime suppressed (8 s later)
        assertEquals(2, a.crossings)
        assertEquals(2, a.vibrations)
        assertEquals(1, a.chimes)
        drive(40.0, 30)
        drive(55.0, 5) // crossing 3 well after 30 s: chime again
        assertEquals(3, a.vibrations)
        assertEquals(2, a.chimes)
        drive(55.0, 120) // staying over never repeats
        assertEquals(3, a.vibrations)
        assertEquals(2, a.chimes)
    }

    @Test
    fun toggledOffEffectsDoNotCount() {
        val a = SpeedAlert().feed(List(3) { 60.0 }, vibrate = false, chime = false)
        assertTrue(a.over)
        assertEquals(1, a.crossings)
        assertEquals(0, a.vibrations)
        assertEquals(0, a.chimes)
    }

    @Test
    fun noLimitOrNoSpeedIsQuiet() {
        val over = SpeedAlert().feed(List(3) { 60.0 })
        assertFalse(over.update(5_000, kmh(60.0), null, SpeedUnit.KMH, true, true).over)
        assertFalse(over.update(5_000, null, limit, SpeedUnit.KMH, true, true).over)
    }
}
