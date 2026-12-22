import Foundation

public struct TripEnd: Sendable, Equatable {
    public let state: SpeedState
    public let summary: TripSummary?

    public init(state: SpeedState, summary: TripSummary?) {
        self.state = state
        self.summary = summary
    }
}

public enum SpeedActions {
    public static let maxSpeedAccMps = 1.5
    public static let altitudeMaxVAccM = 15.0
    public static let altitudeAlpha = 0.2
    public static let headingMinMps = 2.0
    public static let headingMaxAccDeg = 20.0

    public static func onSample(_ state: SpeedState, sample: LocationSample) -> SpeedState {
        let previous = state.lastFix
        if let previous, sample.elapsedMs <= previous.elapsedMs { return state }
        guard sample.lat.isFinite, sample.lon.isFinite, sample.hAccM.isFinite else { return state }
        let t = sample.elapsedMs
        let settings = state.settings

        let measurement = SpeedMeasurement.from(sample: sample, previous: previous)
        let filter = measurement.map { state.filter.update(elapsedMs: t, measurement: $0) } ?? state.filter
        let accepted = measurement != nil && filter.updatedAtMs == t
        let dopplerAcc: Double? = accepted
            ? (measurement?.doppler == true ? sample.speedAccMps : nil)
            : state.dopplerAccMps
        let speed: Double? = filter.isReady ? SpeedFilter.clamp(filtered: filter.speedMps, dopplerAccMps: dopplerAcc) : nil

        let satsUsed = sample.satsUsed ?? state.satsUsed
        let quality = FixQuality.of(hAccM: sample.hAccM, satsUsed: satsUsed, stale: false)
        let motion = state.motion.update(elapsedMs: t, speedMps: speed ?? 0.0)

        var armed = state.autoStartArmed || !motion.moving
        var trip = state.trip.clockTo(t)
        if trip.status == .idle && settings.autoTrip && armed && motion.moving {
            let interval: Int64
            if let last = state.accumulator.lastFixMs, (t - last) <= TripAccumulator.continuousMs {
                interval = t - last
            } else {
                interval = 0
            }
            let start = t - state.accumulator.startPending.movingMs - interval
            trip = started(startMs: start, nowMs: t)
            armed = false
        }

        let (accumulator, delta) = state.accumulator.onFix(
            sample: sample,
            speedMps: speed ?? 0.0,
            before: state.motion,
            after: motion,
            autoPause: settings.autoPause
        )

        let altitude = smoothAltitude(current: state.altitudeM, sample: sample)
        let headingOk = (speed ?? 0.0) > headingMinMps
            && (sample.bearingDeg?.isFinite ?? false)
            && (sample.bearingAccDeg == nil || (sample.bearingAccDeg ?? .infinity) <= headingMaxAccDeg)

        let alert = state.alert.update(
            nowMs: t,
            speedMps: speed,
            limitMps: settings.limitMps,
            unit: settings.unit,
            vibrate: settings.alertVibrate,
            chime: settings.alertChime
        )

        if trip.status != .paused {
            let offset = t - (trip.startMs ?? t)
            var stats = trip.stats + delta
            let maxEligible: Bool
            if accepted {
                if let sAcc = sample.speedAccMps {
                    maxEligible = sAcc <= maxSpeedAccMps && (measurement?.doppler ?? false)
                } else {
                    maxEligible = quality == .good
                }
            } else {
                maxEligible = false
            }
            if maxEligible, let speed {
                stats = stats.withMax(mps: speed, offsetMs: offset)
            }
            if let altitude, altitude != state.altitudeM {
                stats = stats.withAltitude(altitude)
            }
            let series = speed.flatMap { trip.series?.add(elapsedMs: t, mps: $0) } ?? trip.series
            trip.stats = stats
            trip.series = series
            trip = trip.trackOver(alert.over, nowMs: t)
        }

        var next = state
        next.nowMs = max(state.nowMs, t)
        next.lastFix = sample
        next.speedMps = speed
        next.satsUsed = satsUsed
        next.satsVisible = sample.satsVisible ?? state.satsVisible
        next.altitudeM = altitude
        if headingOk { next.headingDeg = sample.bearingDeg }
        next.headingFresh = headingOk
        next.odometerM = state.odometerM + delta.distanceM
        next.trip = trip
        next.alert = alert
        if let speed { next.recent = state.recent.add(elapsedMs: t, mps: speed) }
        next.filter = filter
        next.dopplerAccMps = dopplerAcc
        next.motion = motion
        next.accumulator = accumulator
        next.autoStartArmed = armed
        return next
    }

    public static func onSatellites(_ state: SpeedState, used: Int, visible: Int) -> SpeedState {
        var next = state
        next.satsUsed = max(0, used)
        next.satsVisible = max(0, visible)
        return next
    }

    public static func onTick(_ state: SpeedState, nowMs: Int64) -> SpeedState {
        guard nowMs >= state.nowMs else { return state }
        var next = state
        next.nowMs = nowMs
        if state.trip.startMs != nil {
            next.trip = state.trip.clockTo(nowMs)
        }
        if next.displaySpeedMps == nil && (next.alert.over || next.alert.aboveSinceMs != nil) {
            next.alert = next.alert.quiet()
            next.trip = next.trip.closeOver(nowMs)
        }
        return next
    }

    public static func startTrip(_ state: SpeedState, nowMs: Int64) -> SpeedState {
        guard state.trip.status == .idle else { return state }
        var next = state
        next.trip = started(startMs: nowMs, nowMs: nowMs).trackOver(state.alert.over, nowMs: nowMs)
        next.autoStartArmed = false
        return next
    }

    public static func pauseTrip(_ state: SpeedState, nowMs: Int64) -> SpeedState {
        guard state.trip.status == .recording else { return state }
        var next = state
        var trip = state.trip.clockTo(nowMs).closeOver(nowMs)
        trip.status = .paused
        trip.clockMs = nil
        next.trip = trip
        return next
    }

    public static func resumeTrip(_ state: SpeedState, nowMs: Int64) -> SpeedState {
        guard state.trip.status == .paused else { return state }
        var next = state
        var trip = state.trip
        trip.status = .recording
        trip.clockMs = nowMs
        next.trip = trip.trackOver(state.alert.over, nowMs: nowMs)
        return next
    }

    public static func endTrip(_ state: SpeedState, nowMs: Int64, nowEpochMs: Int64) -> TripEnd {
        guard state.trip.status != .idle else { return TripEnd(state: state, summary: nil) }
        let session = state.trip.clockTo(nowMs).closeOver(nowMs)
        let start = session.startMs ?? nowMs
        let stats = session.stats
        let summary = TripSummary(
            startEpochMs: nowEpochMs - max(0, nowMs - start),
            endEpochMs: nowEpochMs,
            durationMs: stats.elapsedMs,
            movingMs: stats.movingMs,
            distanceM: stats.distanceM,
            maxMps: stats.maxMps,
            maxAtOffsetMs: stats.maxAtOffsetMs,
            altMinM: stats.altMinM,
            altMaxM: stats.altMaxM,
            limitMps: state.settings.limitMps,
            series: session.series?.points ?? [],
            overLimit: session.overLimit
        )
        var next = state
        next.trip = TripSession()
        next.autoStartArmed = !state.moving
        return TripEnd(state: next, summary: summary)
    }

    public static func checkpoint(_ state: SpeedState, nowMs: Int64, nowEpochMs: Int64) -> TripCheckpoint? {
        guard state.trip.status != .idle else { return nil }
        let session = state.trip.clockTo(nowMs).closeOver(nowMs)
        guard let start = session.startMs else { return nil }
        let span = max(0, nowMs - start)
        let series = session.series ?? SpeedSeries.trip(startMs: start)
        return TripCheckpoint(
            paused: session.status == .paused,
            startEpochMs: nowEpochMs - span,
            savedAtEpochMs: nowEpochMs,
            spanMs: span,
            stats: session.stats,
            bucketMs: series.bucketMs,
            series: series.points,
            overLimit: session.overLimit
        )
    }

    public static func restoreTrip(_ state: SpeedState, checkpoint: TripCheckpoint, nowMs: Int64, nowEpochMs: Int64) -> SpeedState {
        guard state.trip.status == .idle else { return state }
        let gone = max(0, nowEpochMs - checkpoint.savedAtEpochMs)
        let start = nowMs - checkpoint.spanMs - gone
        var next = state
        next.trip = TripSession(
            status: .paused,
            startMs: start,
            clockMs: nil,
            stats: checkpoint.stats,
            series: SpeedSeries(
                originMs: start,
                bucketMs: checkpoint.bucketMs,
                maxPoints: SpeedSeries.tripMaxPoints,
                windowMs: nil,
                points: checkpoint.series
            ),
            overLimit: checkpoint.overLimit
        )
        next.autoStartArmed = false
        return next
    }

    public static func resetMax(_ state: SpeedState) -> SpeedState {
        var next = state
        let s = state.trip.stats
        next.trip.stats = TripStats(
            distanceM: s.distanceM,
            movingMs: s.movingMs,
            elapsedMs: s.elapsedMs,
            maxMps: 0.0,
            maxAtOffsetMs: nil,
            altMinM: s.altMinM,
            altMaxM: s.altMaxM
        )
        return next
    }

    public static func setLimit(_ state: SpeedState, limitMps: Double?) -> SpeedState {
        var s = state.settings
        s.limitMps = limitMps
        return applySettings(state, s)
    }

    public static func setLimitInUnit(_ state: SpeedState, value: Int?) -> SpeedState {
        setLimit(state, limitMps: value.map { state.settings.unit.toMps(Double($0)) })
    }

    public static func stepLimit(_ state: SpeedState, steps: Int) -> SpeedState {
        setLimit(state, limitMps: Units.stepLimit(state.settings.limitMps, unit: state.settings.unit, steps: steps))
    }

    public static func setAlertVibrate(_ state: SpeedState, on: Bool) -> SpeedState {
        var s = state.settings; s.alertVibrate = on; return applySettings(state, s)
    }

    public static func setAlertChime(_ state: SpeedState, on: Bool) -> SpeedState {
        var s = state.settings; s.alertChime = on; return applySettings(state, s)
    }

    public static func setUnit(_ state: SpeedState, unit: SpeedUnit) -> SpeedState {
        var s = state.settings; s.unit = unit; return applySettings(state, s)
    }

    public static func cycleUnit(_ state: SpeedState) -> SpeedState {
        setUnit(state, unit: state.settings.unit.next())
    }

    public static func setAutoTrip(_ state: SpeedState, on: Bool) -> SpeedState {
        var s = state.settings; s.autoTrip = on; return applySettings(state, s)
    }

    public static func setAutoPause(_ state: SpeedState, on: Bool) -> SpeedState {
        var s = state.settings; s.autoPause = on; return applySettings(state, s)
    }

    public static func applySettings(_ state: SpeedState, _ settings: SpeedSettings) -> SpeedState {
        let limit: Double?
        if let raw = settings.limitMps, raw.isFinite, raw > 0 {
            limit = Units.snapLimit(settings.unit.fromMps(raw), unit: settings.unit)
        } else {
            limit = nil
        }
        var nextSettings = settings
        nextSettings.limitMps = limit
        var next = state
        next.settings = nextSettings
        if limit == nil {
            next.alert = state.alert.quiet()
            next.trip = state.trip.closeOver(state.nowMs)
        }
        return next
    }

    public static func restoreOdometer(_ state: SpeedState, meters: Double) -> SpeedState {
        guard meters.isFinite else { return state }
        var next = state
        next.odometerM = max(0.0, meters)
        return next
    }

    private static func started(startMs: Int64, nowMs: Int64) -> TripSession {
        TripSession(
            status: .recording,
            startMs: startMs,
            clockMs: startMs,
            series: SpeedSeries.trip(startMs: startMs)
        ).clockTo(nowMs)
    }

    private static func smoothAltitude(current: Double?, sample: LocationSample) -> Double? {
        guard let alt = sample.altMslM, alt.isFinite,
              let vAcc = sample.vAccM, vAcc <= altitudeMaxVAccM else {
            return current
        }
        return current.map { $0 + altitudeAlpha * (alt - $0) } ?? alt
    }
}
