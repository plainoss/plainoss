import Foundation

public struct SpeedSettings: Sendable, Equatable {
    public var unit: SpeedUnit
    public var limitMps: Double?
    public var alertVibrate: Bool
    public var alertChime: Bool
    public var autoTrip: Bool
    public var autoPause: Bool

    public var limitInUnit: Int? {
        limitMps.map { Units.limitInUnit($0, unit: unit) }
    }

    public init(
        unit: SpeedUnit = .kmh,
        limitMps: Double? = nil,
        alertVibrate: Bool = true,
        alertChime: Bool = false,
        autoTrip: Bool = true,
        autoPause: Bool = true
    ) {
        self.unit = unit
        self.limitMps = limitMps
        self.alertVibrate = alertVibrate
        self.alertChime = alertChime
        self.autoTrip = autoTrip
        self.autoPause = autoPause
    }
}

public enum TripStatus: String, Sendable, Equatable {
    case idle
    case recording
    case paused
}

public struct TripSession: Sendable, Equatable {
    public var status: TripStatus
    public var startMs: Int64?
    public var clockMs: Int64?
    public var stats: TripStats
    public var series: SpeedSeries?
    public var overLimit: [OverLimitSegment]
    public var overSinceOffsetMs: Int64?

    public init(
        status: TripStatus = .idle,
        startMs: Int64? = nil,
        clockMs: Int64? = nil,
        stats: TripStats = TripStats(),
        series: SpeedSeries? = nil,
        overLimit: [OverLimitSegment] = [],
        overSinceOffsetMs: Int64? = nil
    ) {
        self.status = status
        self.startMs = startMs
        self.clockMs = clockMs
        self.stats = stats
        self.series = series
        self.overLimit = overLimit
        self.overSinceOffsetMs = overSinceOffsetMs
    }

    func clockTo(_ nowMs: Int64) -> TripSession {
        guard status != .paused else { return self }
        let start = startMs ?? nowMs
        let clock = clockMs ?? nowMs
        guard nowMs >= clock else { return self }
        var copy = self
        copy.startMs = start
        copy.clockMs = nowMs
        copy.stats = stats.withElapsed(stats.elapsedMs + (nowMs - clock))
        copy.series = series ?? SpeedSeries.trip(startMs: start)
        return copy
    }

    func trackOver(_ over: Bool, nowMs: Int64) -> TripSession {
        guard let start = startMs else { return self }
        let offset = nowMs - start
        if over && overSinceOffsetMs == nil {
            var copy = self
            copy.overSinceOffsetMs = offset
            return copy
        } else if !over && overSinceOffsetMs != nil {
            return closeOver(nowMs)
        }
        return self
    }

    func closeOver(_ nowMs: Int64) -> TripSession {
        guard let since = overSinceOffsetMs else { return self }
        guard let start = startMs else {
            var copy = self
            copy.overSinceOffsetMs = nil
            return copy
        }
        let end = max(nowMs - start, since)
        var copy = self
        copy.overLimit = overLimit + [OverLimitSegment(startOffsetMs: since, endOffsetMs: end)]
        copy.overSinceOffsetMs = nil
        return copy
    }
}

public struct SpeedState: Sendable, Equatable {
    public static let dimAfterMs: Int64 = 3_000
    public static let hideAfterMs: Int64 = 6_000

    public var settings: SpeedSettings
    public var nowMs: Int64
    public var lastFix: LocationSample?
    public var speedMps: Double?
    public var satsUsed: Int?
    public var satsVisible: Int?
    public var altitudeM: Double?
    public var headingDeg: Double?
    public var headingFresh: Bool
    public var odometerM: Double
    public var trip: TripSession
    public var alert: SpeedAlert
    public var recent: SpeedSeries
    public var filter: SpeedFilter
    public var dopplerAccMps: Double?
    public var motion: MotionDetector
    public var accumulator: TripAccumulator
    public var autoStartArmed: Bool

    public var fixAgeMs: Int64? { lastFix.map { nowMs - $0.elapsedMs } }
    public var dimmed: Bool { fixAgeMs.map { $0 > Self.dimAfterMs } ?? true }
    public var displaySpeedMps: Double? {
        guard let age = fixAgeMs, age <= Self.hideAfterMs else { return nil }
        return speedMps
    }
    public var displaySpeed: Int? { displaySpeedMps.map(settings.unit.display) }
    public var quality: FixQuality { FixQuality.of(hAccM: lastFix?.hAccM, satsUsed: satsUsed, stale: dimmed) }
    public var accuracyM: Double? { lastFix?.hAccM }
    public var moving: Bool { motion.moving }
    public var autoPaused: Bool { trip.status == .recording && settings.autoPause && !moving }
    public var headingStale: Bool { !headingFresh || dimmed }
    public var tripStats: TripStats { trip.stats }
    public var overBy: Int { alert.overBy }

    public init(
        settings: SpeedSettings = SpeedSettings(),
        nowMs: Int64 = 0,
        lastFix: LocationSample? = nil,
        speedMps: Double? = nil,
        satsUsed: Int? = nil,
        satsVisible: Int? = nil,
        altitudeM: Double? = nil,
        headingDeg: Double? = nil,
        headingFresh: Bool = false,
        odometerM: Double = 0.0,
        trip: TripSession = TripSession(),
        alert: SpeedAlert = SpeedAlert(),
        recent: SpeedSeries = SpeedSeries.recent(),
        filter: SpeedFilter = SpeedFilter(),
        dopplerAccMps: Double? = nil,
        motion: MotionDetector = MotionDetector(),
        accumulator: TripAccumulator = TripAccumulator(),
        autoStartArmed: Bool = true
    ) {
        self.settings = settings
        self.nowMs = nowMs
        self.lastFix = lastFix
        self.speedMps = speedMps
        self.satsUsed = satsUsed
        self.satsVisible = satsVisible
        self.altitudeM = altitudeM
        self.headingDeg = headingDeg
        self.headingFresh = headingFresh
        self.odometerM = odometerM
        self.trip = trip
        self.alert = alert
        self.recent = recent
        self.filter = filter
        self.dopplerAccMps = dopplerAccMps
        self.motion = motion
        self.accumulator = accumulator
        self.autoStartArmed = autoStartArmed
    }

    public static func initial(settings: SpeedSettings = SpeedSettings(), odometerM: Double = 0.0) -> SpeedState {
        SpeedActions.restoreOdometer(SpeedActions.applySettings(SpeedState(), settings), meters: odometerM)
    }
}
