package app.plainoss.speedometer.state

import app.plainoss.speedometer.trip.TripCheckpoint
import app.plainoss.speedometer.trip.TripSummary

/**
 * What start-up does with the trips a killed process left behind (see [TripRecovery.plan]).
 *
 * @property state the engine state, with the trip restored as Paused when it was resumable
 * @property finished a finished trip whose summary should show again; null for none
 * @property toHistory trips to save into history right away
 */
data class TripRecoveryPlan(
    val state: SpeedState,
    val finished: TripSummary?,
    val toHistory: List<TripSummary>,
)

object TripRecovery {
    /**
     * Decides how to recover:
     * - A running or paused trip checkpointed under [TripCheckpoint.RESUME_WINDOW_MS] ago
     *   comes back Paused (the gap counts as a pause); the user resumes or stops it as usual.
     * - An older one, or one that cannot be restored because a trip already runs, is
     *   finished as of its last checkpoint and goes to history when [saveHistory] is on and
     *   it is not trivial. Otherwise it is dropped, as an unattended end would.
     * - A finished trip whose summary was still open comes back to its summary screen when
     *   it ended under the same window ago; an older one is saved like an unattended end.
     */
    fun plan(
        state: SpeedState,
        active: TripCheckpoint?,
        finished: TripSummary?,
        nowMs: Long,
        nowEpochMs: Long,
        saveHistory: Boolean,
    ): TripRecoveryPlan {
        var next = state
        val toHistory = ArrayList<TripSummary>(2)
        fun keep(summary: TripSummary) {
            if (saveHistory && !summary.isTrivial) toHistory += summary
        }
        var reopen: TripSummary? = null
        if (finished != null) {
            if (nowEpochMs - finished.endEpochMs < TripCheckpoint.RESUME_WINDOW_MS) reopen = finished else keep(finished)
        }
        if (active != null) {
            if (active.resumable(nowEpochMs) && state.trip.status == TripStatus.Idle) {
                next = SpeedActions.restoreTrip(state, active, nowMs, nowEpochMs)
            } else {
                keep(active.summary(state.settings.limitMps))
            }
        }
        return TripRecoveryPlan(next, reopen, toHistory)
    }
}
