import Foundation

public struct TripRecoveryPlan: Sendable, Equatable {
    public let state: SpeedState
    public let finished: TripSummary?
    public let toHistory: [TripSummary]

    public init(state: SpeedState, finished: TripSummary?, toHistory: [TripSummary]) {
        self.state = state
        self.finished = finished
        self.toHistory = toHistory
    }
}

public enum TripRecovery {
    public static func plan(
        state: SpeedState,
        active: TripCheckpoint?,
        finished: TripSummary?,
        nowMs: Int64,
        nowEpochMs: Int64,
        saveHistory: Bool
    ) -> TripRecoveryPlan {
        var next = state
        var toHistory: [TripSummary] = []
        func keep(_ summary: TripSummary) {
            if saveHistory && !summary.isTrivial {
                toHistory.append(summary)
            }
        }
        var reopen: TripSummary?
        if let finished {
            if nowEpochMs - finished.endEpochMs < TripCheckpoint.resumeWindowMs {
                reopen = finished
            } else {
                keep(finished)
            }
        }
        if let active {
            if active.resumable(nowEpochMs: nowEpochMs) && state.trip.status == .idle {
                next = SpeedActions.restoreTrip(state, checkpoint: active, nowMs: nowMs, nowEpochMs: nowEpochMs)
            } else {
                keep(active.summary(limitMps: state.settings.limitMps))
            }
        }
        return TripRecoveryPlan(state: next, finished: reopen, toHistory: toHistory)
    }
}
