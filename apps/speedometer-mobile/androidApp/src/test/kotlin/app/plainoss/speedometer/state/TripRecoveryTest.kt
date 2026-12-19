package app.plainoss.speedometer.state

import app.plainoss.speedometer.Traces
import app.plainoss.speedometer.Traces.T0
import app.plainoss.speedometer.trip.OverLimitSegment
import app.plainoss.speedometer.trip.TripCheckpoint
import app.plainoss.speedometer.trip.TripCheckpointCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A trip survives the process being killed: checkpoint, codec, restore, recovery plan. */
class TripRecoveryTest {
    private val epoch = 1_800_000_000_000L
    private val hour = 3_600_000L

    /** 120 s at 15 m/s with a 10 m/s limit: an auto-started trip with an over-limit stretch in progress. */
    private fun driving(): SpeedState {
        val start = SpeedActions.setLimit(SpeedState.initial(), 10.0)
        return Traces.run(start, Traces.drive(120, { 15.0 }))
    }

    private fun roundTrip(checkpoint: TripCheckpoint) = assertNotNull(TripCheckpointCodec.decode(TripCheckpointCodec.encode(checkpoint)))

    @Test
    fun checkpointHoldsTheTripWithoutChangingIt() {
        val s = driving()
        val now = T0 + 120_000
        val cp = assertNotNull(SpeedActions.checkpoint(s, now, epoch))
        assertEquals(s.trip.status, TripStatus.Recording, "the live trip keeps recording")
        assertNotNull(s.trip.overSinceOffsetMs, "and keeps its open over-limit stretch")
        assertEquals(false, cp.paused)
        assertEquals(now - s.trip.startMs!!, cp.spanMs)
        assertEquals(epoch - cp.spanMs, cp.startEpochMs)
        assertEquals(epoch, cp.savedAtEpochMs)
        assertEquals(s.tripStats, cp.stats)
        assertEquals(s.trip.series!!.points, cp.series)
        assertEquals(OverLimitSegment(s.trip.overSinceOffsetMs!!, cp.spanMs), cp.overLimit.last(), "closed at the checkpoint")
        assertNull(SpeedActions.checkpoint(SpeedState.initial(), now, epoch), "nothing to save when idle")
    }

    @Test
    fun restoresAfterARebootAsPausedAndCarriesOn() {
        val before = driving()
        val cp = roundTrip(assertNotNull(SpeedActions.checkpoint(before, T0 + 120_000, epoch)))

        // Rebooted: the elapsed clock starts again near zero; 10 minutes passed on the wall clock.
        val bootNow = 5_000L
        val gone = 10 * 60_000L
        var s = SpeedActions.restoreTrip(SpeedState.initial(before.settings), cp, bootNow, epoch + gone)
        assertEquals(TripStatus.Paused, s.trip.status)
        assertEquals(cp.stats, s.tripStats, "durations and totals come back exactly (to the centimetre)")
        assertEquals(bootNow - cp.spanMs - gone, s.trip.startMs)

        // A paused trip ignores fixes; resume, drive another minute, then stop.
        s = Traces.run(s, Traces.drive(30, { 15.0 }, startMs = bootNow + 1_000))
        assertEquals(cp.stats.distanceM, s.tripStats.distanceM)
        s = SpeedActions.resumeTrip(s, bootNow + 31_000)
        s = Traces.run(s, Traces.drive(60, { 15.0 }, startMs = bootNow + 32_000))
        val endNow = bootNow + 92_000
        val summary = assertNotNull(SpeedActions.endTrip(s, endNow, epoch + gone + 92_000).summary)

        assertEquals(cp.startEpochMs, summary.startEpochMs, "the trip keeps its real start")
        assertEquals(cp.stats.elapsedMs + 61_000, summary.durationMs, "the time away is a pause, not trip time")
        assertTrue(summary.distanceM > cp.stats.distanceM + 800, "distance keeps adding up: ${summary.distanceM}")
        assertTrue(summary.series.size > cp.series.size)
        assertTrue(summary.series.zipWithNext().all { (a, b) -> a.offsetMs < b.offsetMs }, "series offsets stay ordered")
        assertTrue(summary.series.last().offsetMs >= cp.spanMs + gone, "new samples sit after the gap")
        assertTrue(summary.overLimit.size >= 2, "stretch before the kill plus the one after resuming")
    }

    @Test
    fun pausedTripsRestoreTheSame() {
        val paused = SpeedActions.pauseTrip(driving(), T0 + 120_000)
        val cp = roundTrip(assertNotNull(SpeedActions.checkpoint(paused, T0 + 180_000, epoch)))
        assertTrue(cp.paused)
        assertEquals(paused.tripStats, cp.stats, "no time counts while paused")
        val s = SpeedActions.restoreTrip(SpeedState.initial(), cp, 1_000, epoch + 1_000)
        assertEquals(TripStatus.Paused, s.trip.status)
    }

    @Test
    fun restoreLeavesARunningTripAlone() {
        val running = driving()
        val cp = assertNotNull(SpeedActions.checkpoint(running, T0 + 120_000, epoch))
        assertSame(running, SpeedActions.restoreTrip(running, cp, T0 + 121_000, epoch + 1_000))
    }

    @Test
    fun recentCheckpointResumesOldOneGoesToHistory() {
        val cp = assertNotNull(SpeedActions.checkpoint(driving(), T0 + 120_000, epoch))
        val idle = SpeedState.initial()

        val fresh = TripRecovery.plan(idle, cp, null, 1_000, epoch + hour, saveHistory = true)
        assertEquals(TripStatus.Paused, fresh.state.trip.status)
        assertEquals(emptyList(), fresh.toHistory)
        assertNull(fresh.finished)

        val stale = TripRecovery.plan(idle, cp, null, 1_000, epoch + 3 * hour, saveHistory = true)
        assertEquals(TripStatus.Idle, stale.state.trip.status)
        val saved = stale.toHistory.single()
        assertEquals(cp.startEpochMs, saved.startEpochMs)
        assertEquals(epoch, saved.endEpochMs, "ends at the last checkpoint, not when the app came back")
        assertEquals(cp.stats.distanceM, saved.distanceM)

        assertEquals(emptyList(), TripRecovery.plan(idle, cp, null, 1_000, epoch + 3 * hour, saveHistory = false).toHistory)
        val trivial = cp.copy(stats = cp.stats.copy(distanceM = 20.0))
        assertEquals(emptyList(), TripRecovery.plan(idle, trivial, null, 1_000, epoch + 3 * hour, saveHistory = true).toHistory)
    }

    @Test
    fun aTripThatAlreadyStartedWins() {
        val running = driving()
        val cp = assertNotNull(SpeedActions.checkpoint(running, T0 + 120_000, epoch))
        val plan = TripRecovery.plan(running, cp, null, T0 + 121_000, epoch + 1_000, saveHistory = true)
        assertSame(running, plan.state)
        assertEquals(1, plan.toHistory.size)
    }

    @Test
    fun unsavedSummaryComesBackOrIsSaved() {
        val summary = assertNotNull(SpeedActions.endTrip(driving(), T0 + 120_000, epoch).summary)
        val idle = SpeedState.initial()

        val fresh = TripRecovery.plan(idle, null, summary, 1_000, epoch + hour, saveHistory = true)
        assertEquals(summary, fresh.finished)
        assertEquals(emptyList(), fresh.toHistory)

        val stale = TripRecovery.plan(idle, null, summary, 1_000, epoch + 3 * hour, saveHistory = true)
        assertNull(stale.finished)
        assertEquals(listOf(summary), stale.toHistory)
        assertEquals(emptyList(), TripRecovery.plan(idle, null, summary, 1_000, epoch + 3 * hour, saveHistory = false).toHistory)
    }
}
