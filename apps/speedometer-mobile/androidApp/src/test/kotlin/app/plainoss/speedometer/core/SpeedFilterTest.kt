package app.plainoss.speedometer.core

import app.plainoss.speedometer.SeededRandom
import app.plainoss.speedometer.Traces
import app.plainoss.speedometer.state.SpeedState
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpeedFilterTest {
    private fun doppler(v: Double, acc: Double = 0.5) = SpeedMeasurement(v, acc, doppler = true)

    @Test
    fun stepFromZeroToTwentyReachesNinetyPercentWithinTwoSeconds() {
        var f = SpeedFilter()
        for (t in 0..10) f = f.update(t * 1000L, doppler(0.0))
        f = f.update(11_000, doppler(20.0))
        f = f.update(12_000, doppler(20.0))
        assertTrue(f.speedMps > 18.0, "after 2 s: ${f.speedMps}")
    }

    @Test
    fun stepThroughTheEngineReachesNinetyPercentWithinTwoSeconds() {
        val trace = Traces.drive(14, { t -> if (t < 10) 0.0 else 20.0 })
        val states = Traces.history(SpeedState.initial(), trace)
        val atTwoSeconds = states[11].displaySpeedMps
        assertNotNull(atTwoSeconds)
        assertTrue(atTwoSeconds > 18.0, "after 2 s: $atTwoSeconds")
    }

    @Test
    fun firstReadingSeedsTheFilter() {
        val f = SpeedFilter().update(5_000, doppler(12.0))
        assertTrue(f.isReady)
        assertEquals(12.0, f.speedMps)
        assertEquals(0.25, f.variance, 1e-12)
    }

    @Test
    fun clampsSmallSpeedsToZero() {
        assertEquals(0.0, SpeedFilter.clamp(0.79, null))
        assertEquals(0.0, SpeedFilter.clamp(1.5, 2.0))
        assertEquals(2.1, SpeedFilter.clamp(2.1, 2.0))
        assertEquals(0.9, SpeedFilter.clamp(0.9, null))
        val crawl = Traces.drive(10, { 0.5 }, speedAccMps = 0.4)
        assertEquals(0.0, Traces.run(SpeedState.initial(), crawl).displaySpeedMps)
    }

    @Test
    fun rejectsSingleSpikes() {
        var f = SpeedFilter()
        for (t in 0..10) f = f.update(t * 1000L, doppler(20.0))
        f = f.update(11_000, doppler(45.0))
        assertEquals(20.0, f.speedMps, 1e-9)
        assertEquals(1, f.rejectStreak)
        f = f.update(12_000, doppler(20.2))
        assertEquals(20.0, f.speedMps, 0.3)
        assertEquals(0, f.rejectStreak)
        // Impossible speeds never count, not even toward a re-seed.
        repeat(5) { i -> f = f.update(13_000L + i * 1000, doppler(150.0)) }
        assertEquals(20.0, f.speedMps, 0.3)
    }

    @Test
    fun reseedsAfterPersistentJumps() {
        var f = SpeedFilter()
        for (t in 0..5) f = f.update(t * 1000L, doppler(0.0))
        // Starting on a wrong seed: three consistent readings far away win.
        f = f.update(5_100, doppler(30.0))
        f = f.update(5_200, doppler(30.0))
        f = f.update(5_300, doppler(30.0))
        assertEquals(30.0, f.speedMps, 1e-9)
    }

    @Test
    fun spikesDoNotReachTheDisplay() {
        val trace = Traces.drive(30, { 20.0 }).map { if (it.elapsedMs == Traces.T0 + 15_000) it.copy(speedMps = 60.0) else it }
        val states = Traces.history(SpeedState.initial(), trace)
        assertTrue(states.all { abs((it.displaySpeedMps ?: 20.0) - 20.0) < 0.5 })
    }

    @Test
    fun positionFallbackWithinFivePercent() {
        val rng = SeededRandom(7)
        val trace = Traces.drive(60, { 10.0 }, rng = rng, positionJitterM = 1.0, doppler = false, hAccM = 4.0)
        val states = Traces.history(SpeedState.initial(), trace)
        val tail = states.drop(20).map { it.displaySpeedMps!! }
        assertEquals(10.0, tail.average(), 0.5)
        assertTrue(tail.all { abs(it - 10.0) < 1.5 }, "$tail")
        assertFalse(states.last().filter.speedMps.isNaN())
    }

    @Test
    fun inaccurateDopplerFallsBackToPositions() {
        val prev = Traces.fix(1_000, speedMps = 9.0, speedAccMps = 3.0)
        val next = Traces.fix(2_000, at = Geo.destination(prev.lat, prev.lon, 90.0, 10.0), speedMps = 30.0, speedAccMps = 3.0)
        val m = SpeedMeasurement.from(next, prev)
        assertNotNull(m)
        assertFalse(m.doppler)
        assertEquals(10.0, m.mps, 1e-6)
        assertEquals(8.0, m.sigmaMps, 1e-9)
    }

    @Test
    fun dopplerWithUnknownAccuracyIsUsed() {
        val m = SpeedMeasurement.from(Traces.fix(1_000, speedMps = 9.0, speedAccMps = null), null)
        assertNotNull(m)
        assertTrue(m.doppler)
        assertEquals(SpeedMeasurement.UNKNOWN_DOPPLER_ACC_MPS, m.sigmaMps)
    }

    @Test
    fun derivedSpeedNeedsSaneSpacingAndAccuracy() {
        val prev = Traces.fix(1_000)
        val far = Geo.destination(prev.lat, prev.lon, 90.0, 50.0)
        assertNull(SpeedMeasurement.from(Traces.fix(1_300, far), prev), "Δt < 0.5 s")
        assertNull(SpeedMeasurement.from(Traces.fix(7_000, far), prev), "Δt > 5 s")
        assertNull(SpeedMeasurement.from(Traces.fix(2_000, far, hAccM = 30.0), prev), "inaccurate")
        assertNull(SpeedMeasurement.from(Traces.fix(2_000, far), null), "no previous fix")
        // Displacement inside the accuracy radius is jitter, not motion.
        val near = Geo.destination(prev.lat, prev.lon, 90.0, 3.0)
        assertEquals(0.0, SpeedMeasurement.from(Traces.fix(2_000, near), prev)?.mps)
    }
}
