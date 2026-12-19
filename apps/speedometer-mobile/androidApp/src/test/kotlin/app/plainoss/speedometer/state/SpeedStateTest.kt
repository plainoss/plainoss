package app.plainoss.speedometer.state

import app.plainoss.speedometer.SeededRandom
import app.plainoss.speedometer.Traces
import app.plainoss.speedometer.Traces.T0
import app.plainoss.speedometer.core.FixQuality
import app.plainoss.speedometer.core.SpeedUnit
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Reference scenarios from the spec, run through the public reducers. */
class SpeedStateTest {
    private fun kmh(v: Double) = SpeedUnit.KMH.toMps(v)

    @Test
    fun staleAfterThreeSecondsAndBlankAfterSix() {
        var s = SpeedActions.onSample(SpeedState.initial(), Traces.fix(T0, speedMps = 10.0))
        assertEquals(FixQuality.Good, s.quality)
        s = SpeedActions.onTick(s, T0 + 3_000)
        assertFalse(s.dimmed)
        assertEquals(FixQuality.Good, s.quality)
        s = SpeedActions.onTick(s, T0 + 3_001)
        assertTrue(s.dimmed)
        assertEquals(FixQuality.Searching, s.quality)
        assertEquals(10.0, s.displaySpeedMps)
        s = SpeedActions.onTick(s, T0 + 6_000)
        assertEquals(36, s.displaySpeed)
        s = SpeedActions.onTick(s, T0 + 6_001)
        assertNull(s.displaySpeedMps)
        assertNull(s.displaySpeed)
        s = SpeedActions.onSample(s, Traces.fix(T0 + 8_000, speedMps = 10.0))
        assertFalse(s.dimmed)
        assertEquals(10.0, s.displaySpeedMps!!, 0.01)
    }

    @Test
    fun autoStartedTripNeverMovesLongerThanItLasts() {
        val trace = Traces.drive(60, { t -> if (t < 5) 0.0 else 15.0 })
        val states = Traces.history(SpeedState.initial(), trace)
        for (s in states) assertTrue(s.tripStats.movingMs <= s.tripStats.elapsedMs, "moving ${s.tripStats.movingMs} > ${s.tripStats.elapsedMs}")
        val end = states.last()
        val summary = assertNotNull(SpeedActions.endTrip(end, end.nowMs, 0).summary)
        assertTrue(summary.movingMs <= summary.durationMs, "moving ${summary.movingMs} > ${summary.durationMs}")
    }

    @Test
    fun beforeAnyFixEverythingIsSearching() {
        val s = SpeedActions.onTick(SpeedState.initial(), 5_000)
        assertTrue(s.dimmed)
        assertEquals(FixQuality.Searching, s.quality)
        assertNull(s.displaySpeedMps)
        assertNull(s.trip.startMs)
    }

    @Test
    fun tenMinutesStationaryWithJitterAddsUnderFiveMeters() {
        val trace = Traces.drive(600, { 0.0 }, rng = SeededRandom(1), positionJitterM = 8.0, speedJitterMps = 0.4, speedAccMps = 0.6, hAccM = 8.0)
        val states = Traces.history(SpeedState.initial(), trace)
        val end = states.last()
        assertTrue(states.none { it.moving })
        assertTrue(end.odometerM < 5.0, "odometer ${end.odometerM}")
        assertTrue(end.tripStats.distanceM < 5.0)
        assertEquals(TripStatus.Idle, end.trip.status)
        assertEquals(0, end.displaySpeed)
    }

    @Test
    fun stationaryWithoutDopplerStaysPut() {
        val trace = Traces.drive(600, { 0.0 }, rng = SeededRandom(2), positionJitterM = 4.0, doppler = false, hAccM = 8.0)
        val end = Traces.run(SpeedState.initial(), trace)
        assertFalse(end.moving)
        assertTrue(end.odometerM < 5.0, "odometer ${end.odometerM}")
    }

    @Test
    fun straightKilometerAtTenMetersPerSecond() {
        val trace = Traces.drive(100, { 10.0 }, rng = SeededRandom(5), positionJitterM = 2.0, speedJitterMps = 0.2)
        val end = Traces.run(SpeedState.initial(), trace)
        assertEquals(1_000.0, end.odometerM, 10.0)
        assertEquals(1_000.0, end.tripStats.distanceM, 10.0)
        assertEquals(TripStatus.Recording, end.trip.status)
        assertEquals(100_000L, end.tripStats.movingMs)
        assertEquals(10.0, end.tripStats.avgMps!!, 0.1)
        assertEquals(10.0, end.tripStats.maxMps, 0.3)
    }

    @Test
    fun twentySecondTunnelIsBridged() {
        val trace = Traces.drive(140, { 15.0 }, skip = { it in 61..80 })
        val end = Traces.run(SpeedState.initial(), trace)
        assertEquals(15.0 * 140, end.tripStats.distanceM, 15.0 * 140 * 0.01)
        assertEquals(140_000L, end.tripStats.movingMs)
        assertEquals(15.0, end.tripStats.avgMps!!, 0.15)
    }

    @Test
    fun gapsOverThirtySecondsAreNotBridged() {
        val trace = Traces.drive(140, { 15.0 }, skip = { it in 61..100 })
        val end = Traces.run(SpeedState.initial(), trace)
        // 60 s before plus 39 s after the 40 s gap; the gap itself adds nothing.
        assertEquals(15.0 * 99, end.tripStats.distanceM, 15.0)
        assertEquals(99_000L, end.tripStats.movingMs)
    }

    private val redLight: (Int) -> Double = { t ->
        when {
            t < 60 -> 15.0
            t < 65 -> 15.0 - 3.0 * (t - 60)
            t < 125 -> 0.0
            t < 130 -> 3.0 * (t - 125)
            else -> 15.0
        }
    }

    @Test
    fun sixtySecondRedLightFreezesMovingTimeAndAverage() {
        val states = Traces.history(SpeedState.initial(), Traces.drive(190, redLight))
        val atStop = states[65]
        val beforeGreen = states[125]
        assertEquals(atStop.tripStats.movingMs, beforeGreen.tripStats.movingMs)
        assertEquals(atStop.tripStats.distanceM, beforeGreen.tripStats.distanceM)
        assertEquals(atStop.tripStats.avgMps, beforeGreen.tripStats.avgMps)
        assertTrue(states[100].autoPaused)
        assertFalse(states[100].moving)
        assertFalse(states[150].autoPaused)
        val end = states.last()
        assertEquals(130_000.0, end.tripStats.movingMs.toDouble(), 2_000.0)
        assertEquals(TripStatus.Recording, end.trip.status, "auto-pause does not end the trip")
        val expected = 15.0 * 60 + 37.5 + 37.5 + 15.0 * 60
        assertEquals(expected, end.tripStats.distanceM, expected * 0.01)
    }

    @Test
    fun withoutAutoPauseStopsCountAsMovingTime() {
        val start = SpeedState.initial(SpeedSettings(autoPause = false))
        val end = Traces.run(start, Traces.drive(190, redLight))
        assertEquals(190_000L, end.tripStats.movingMs)
        assertFalse(end.autoPaused)
    }

    @Test
    fun tripStartsAutomaticallyAndWaitsForAStopAfterAManualEnd() {
        var s = Traces.run(SpeedState.initial(), Traces.drive(10, { 0.0 }))
        assertEquals(TripStatus.Idle, s.trip.status)
        s = Traces.run(s, Traces.drive(30, { 12.0 }, startMs = T0 + 11_000))
        assertEquals(TripStatus.Recording, s.trip.status)
        // From the last slow fix: the interval up to the first fast fix is moving time too.
        assertEquals(T0 + 10_000, s.trip.startMs)

        val end = SpeedActions.endTrip(s, T0 + 41_000, nowEpochMs = 1_800_000_000_000)
        assertNotNull(end.summary)
        s = end.state
        assertEquals(TripStatus.Idle, s.trip.status)
        s = Traces.run(s, Traces.drive(30, { 12.0 }, startMs = T0 + 42_000))
        assertEquals(TripStatus.Idle, s.trip.status, "no immediate restart while still driving")
        s = Traces.run(s, Traces.drive(10, { 0.0 }, startMs = T0 + 73_000))
        assertFalse(s.moving)
        s = Traces.run(s, Traces.drive(10, { 12.0 }, startMs = T0 + 84_000))
        assertEquals(TripStatus.Recording, s.trip.status)
    }

    @Test
    fun manualTripsWhenAutoStartIsOff() {
        val start = SpeedState.initial(SpeedSettings(autoTrip = false))
        var s = Traces.run(start, Traces.drive(30, { 10.0 }))
        assertEquals(TripStatus.Idle, s.trip.status)
        assertEquals(300.0, s.tripStats.distanceM, 5.0, "idle totals still run like a trip meter")
        assertNull(SpeedActions.endTrip(s, T0 + 30_000, 0).summary)
        s = SpeedActions.startTrip(s, T0 + 30_000)
        assertEquals(TripStatus.Recording, s.trip.status)
        assertEquals(0.0, s.tripStats.distanceM)
        assertSame(s, SpeedActions.startTrip(s, T0 + 30_500), "start is a no-op while recording")
        s = Traces.run(s, Traces.drive(10, { 10.0 }, startMs = T0 + 31_000, startDistanceM = 310.0))
        assertEquals(110.0, s.tripStats.distanceM, 2.0, "11 intervals since the start at 30 s")
    }

    @Test
    fun pausedTripsFreezeButTheOdometerRuns() {
        var s = Traces.run(SpeedState.initial(), Traces.drive(20, { 10.0 }))
        val before = s.tripStats
        val odo = s.odometerM
        s = SpeedActions.pauseTrip(s, T0 + 20_000)
        assertEquals(TripStatus.Paused, s.trip.status)
        s = Traces.run(s, Traces.drive(60, { 10.0 }, startMs = T0 + 21_000, startDistanceM = 210.0))
        assertEquals(before.distanceM, s.tripStats.distanceM)
        assertEquals(before.movingMs, s.tripStats.movingMs)
        assertEquals(before.elapsedMs, s.tripStats.elapsedMs)
        assertEquals(odo + 600.0, s.odometerM, 15.0)
        s = SpeedActions.resumeTrip(s, T0 + 81_000)
        s = Traces.run(s, Traces.drive(10, { 10.0 }, startMs = T0 + 82_000, startDistanceM = 820.0))
        assertEquals(before.distanceM + 110.0, s.tripStats.distanceM, 2.0, "11 intervals since the last fix at 81 s")
        assertEquals(before.elapsedMs + 11_000, s.tripStats.elapsedMs)
    }

    @Test
    fun endTripSummarisesSpeedAlertAndChart() {
        val settings = SpeedSettings(limitMps = kmh(50.0), alertVibrate = true, alertChime = true)
        val profile: (Int) -> Double = { t -> kmh(if (t in 60 until 90) 60.0 else 40.0) }
        val states = Traces.history(SpeedState.initial(settings), Traces.drive(150, profile, altitude = { t -> 500.0 + t }))
        val overState = states[70]
        assertTrue(overState.alert.over)
        assertEquals(10, overState.overBy)
        val s = states.last()
        assertFalse(s.alert.over)
        assertEquals(1, s.alert.vibrations)
        assertEquals(1, s.alert.chimes)

        val nowEpoch = 1_800_000_000_000L
        val (after, summary) = SpeedActions.endTrip(s, T0 + 150_000, nowEpoch)
        assertNotNull(summary)
        val startMs = s.trip.startMs!!
        assertEquals(nowEpoch - (T0 + 150_000 - startMs), summary.startEpochMs)
        assertEquals(nowEpoch, summary.endEpochMs)
        assertEquals(s.tripStats.distanceM, summary.distanceM)
        assertEquals(kmh(60.0), summary.maxMps, 0.3)
        assertEquals(1, summary.overLimit.size)
        assertEquals(28_000.0, summary.overLimit.single().durationMs.toDouble(), 2_000.0)
        assertTrue(summary.series.size in 100..600)
        assertEquals(kmh(60.0), summary.series.maxOf { it.maxMps }, 0.3)
        assertTrue(summary.maxAtOffsetMs!! in 60_000L..90_000L)
        assertEquals(kmh(50.0), summary.limitMps!!, 1e-9)
        assertTrue(summary.altMinM!! >= 500.0 && summary.altMaxM!! <= 650.0 && summary.altMaxM > summary.altMinM)
        assertEquals(TripStatus.Idle, after.trip.status)
        assertEquals(s.odometerM, after.odometerM)
    }

    @Test
    fun alertDropsWhenTheSignalIsLost() {
        val settings = SpeedSettings(limitMps = kmh(50.0))
        var s = Traces.run(SpeedState.initial(settings), Traces.drive(10, { kmh(70.0) }))
        assertTrue(s.alert.over)
        assertTrue(s.trip.overSinceOffsetMs != null)
        s = SpeedActions.onTick(s, T0 + 16_001)
        assertFalse(s.alert.over)
        assertEquals(1, s.trip.overLimit.size)
        assertNull(s.trip.overSinceOffsetMs)
    }

    @Test
    fun maxOnlyFromAccurateFixesAndResets() {
        var s = Traces.run(SpeedState.initial(), Traces.drive(30, { 20.0 }, speedAccMps = 2.0))
        assertEquals(TripStatus.Recording, s.trip.status)
        assertEquals(0.0, s.tripStats.maxMps)
        s = Traces.run(s, Traces.drive(10, { 20.0 }, startMs = T0 + 31_000, startDistanceM = 620.0))
        assertEquals(20.0, s.tripStats.maxMps, 0.2)
        assertNotNull(s.tripStats.maxAtOffsetMs)
        s = SpeedActions.resetMax(s)
        assertEquals(0.0, s.tripStats.maxMps)
        assertNull(s.tripStats.maxAtOffsetMs)
    }

    @Test
    fun altitudeIsSmoothedAndGatedByVerticalAccuracy() {
        var s = SpeedActions.onSample(SpeedState.initial(), Traces.fix(T0, altMslM = 500.0, vAccM = 5.0))
        assertEquals(500.0, s.altitudeM)
        s = SpeedActions.onSample(s, Traces.fix(T0 + 1_000, altMslM = 600.0, vAccM = 5.0))
        assertEquals(520.0, s.altitudeM!!, 1e-9)
        s = SpeedActions.onSample(s, Traces.fix(T0 + 2_000, altMslM = 900.0, vAccM = 20.0))
        assertEquals(520.0, s.altitudeM!!, 1e-9)
        s = SpeedActions.onSample(s, Traces.fix(T0 + 3_000, altMslM = 900.0, vAccM = null))
        assertEquals(520.0, s.altitudeM!!, 1e-9)
        assertNull(SpeedActions.onSample(SpeedState.initial(), Traces.fix(T0, altMslM = 500.0, vAccM = 16.0)).altitudeM)
    }

    @Test
    fun headingNeedsSpeedAndAccuracy() {
        var s = Traces.run(SpeedState.initial(), Traces.drive(5, { 10.0 }))
        assertEquals(90.0, s.headingDeg)
        assertFalse(s.headingStale)
        s = SpeedActions.onSample(s, Traces.fix(T0 + 6_000, speedMps = 10.0, bearingDeg = 120.0, bearingAccDeg = 30.0))
        assertEquals(90.0, s.headingDeg)
        assertTrue(s.headingStale)
        s = Traces.run(s, Traces.drive(10, { 1.0 }, startMs = T0 + 7_000))
        assertEquals(90.0, s.headingDeg, "last value kept")
        assertTrue(s.headingStale)
    }

    @Test
    fun unitAndLimitSettings() {
        var s = SpeedState.initial(SpeedSettings(limitMps = kmh(49.7)))
        assertEquals(50, s.settings.limitInUnit)
        assertEquals(kmh(50.0), s.settings.limitMps!!, 1e-9)
        s = SpeedActions.setUnit(s, SpeedUnit.MPH)
        assertEquals(31, s.settings.limitInUnit)
        assertEquals(SpeedUnit.MPH.toMps(31.0), s.settings.limitMps!!, 1e-9)
        s = SpeedActions.cycleUnit(s)
        assertEquals(SpeedUnit.KNOTS, s.settings.unit)
        s = SpeedActions.setLimit(s, null)
        assertNull(s.settings.limitInUnit)
        s = SpeedActions.stepLimit(s, 1)
        assertEquals(SpeedUnit.KNOTS.defaultLimit, s.settings.limitInUnit)
        s = SpeedActions.stepLimit(s, -3)
        assertEquals(SpeedUnit.KNOTS.defaultLimit - 3, s.settings.limitInUnit)
        s = SpeedActions.setLimitInUnit(s, 1_000)
        assertEquals(SpeedUnit.KNOTS.limitRange.last, s.settings.limitInUnit)
        s = SpeedActions.setAlertChime(SpeedActions.setAlertVibrate(s, false), true)
        assertFalse(s.settings.alertVibrate)
        assertTrue(s.settings.alertChime)
        s = SpeedActions.setAutoPause(SpeedActions.setAutoTrip(s, false), false)
        assertFalse(s.settings.autoTrip || s.settings.autoPause)
    }

    @Test
    fun turningTheLimitOffClearsTheAlert() {
        var s = Traces.run(SpeedState.initial(SpeedSettings(limitMps = kmh(50.0))), Traces.drive(10, { kmh(70.0) }))
        assertTrue(s.alert.over)
        s = SpeedActions.setLimit(s, null)
        assertFalse(s.alert.over)
        assertEquals(1, s.trip.overLimit.size)
    }

    @Test
    fun odometerIsRestoredAndNeverResetByTrips() {
        var s = SpeedState.initial(odometerM = 12_345.0)
        s = Traces.run(s, Traces.drive(100, { 10.0 }))
        assertEquals(13_345.0, s.odometerM, 10.0)
        s = SpeedActions.endTrip(s, T0 + 100_000, 0).state
        assertEquals(13_345.0, s.odometerM, 10.0)
        assertEquals(99_000.0, SpeedActions.restoreOdometer(s, 99_000.0).odometerM)
        assertEquals(s.odometerM, SpeedActions.restoreOdometer(s, Double.NaN).odometerM)
    }

    @Test
    fun satelliteCountsDecideQuality() {
        var s = SpeedActions.onSample(SpeedState.initial(), Traces.fix(T0, speedMps = 5.0, satsUsed = null, satsVisible = null))
        assertEquals(FixQuality.Good, s.quality, "unknown satellites: accuracy decides")
        s = SpeedActions.onSatellites(s, used = 4, visible = 9)
        assertEquals(FixQuality.Weak, s.quality)
        assertEquals(9, s.satsVisible)
        s = SpeedActions.onSatellites(s, used = 8, visible = 12)
        assertEquals(FixQuality.Good, s.quality)
        s = SpeedActions.onSample(s, Traces.fix(T0 + 1_000, speedMps = 5.0, hAccM = 20.0, satsUsed = null))
        assertEquals(FixQuality.Weak, s.quality)
        assertEquals(8, s.satsUsed, "kept from the status callback")
        assertEquals(20.0, s.accuracyM)
    }

    @Test
    fun ignoresOutOfOrderAndInvalidFixes() {
        val s = SpeedActions.onSample(SpeedState.initial(), Traces.fix(T0, speedMps = 5.0))
        assertSame(s, SpeedActions.onSample(s, Traces.fix(T0, speedMps = 9.0)))
        assertSame(s, SpeedActions.onSample(s, Traces.fix(T0 - 1, speedMps = 9.0)))
        assertSame(s, SpeedActions.onSample(s, Traces.fix(T0 + 1_000, speedMps = 9.0).copy(lat = Double.NaN)))
        assertSame(s, SpeedActions.onTick(s, T0 - 5))
    }

    @Test
    fun sparklineHoldsTheLastNinetySeconds() {
        val s = Traces.run(SpeedState.initial(), Traces.drive(300, { t -> 10.0 + (t % 7) * 0.1 }))
        val points = s.recent.points
        assertTrue(points.size in 90..91)
        assertEquals(T0 + 300_000, points.last().offsetMs)
        assertTrue(points.all { abs(it.meanMps - 10.3) < 0.5 })
        assertTrue(s.trip.series!!.points.size in 290..301)
    }
}
