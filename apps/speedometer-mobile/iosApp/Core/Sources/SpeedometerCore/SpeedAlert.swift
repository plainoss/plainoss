import Foundation

public struct SpeedAlert: Sendable, Equatable {
    public static let triggerAfterMs: Int64 = 2_000
    public static let chimeIntervalMs: Int64 = 30_000

    public let over: Bool
    public let overBy: Int
    public let aboveSinceMs: Int64?
    public let lastChimeMs: Int64?
    public let crossings: Int
    public let vibrations: Int
    public let chimes: Int

    public init(
        over: Bool = false,
        overBy: Int = 0,
        aboveSinceMs: Int64? = nil,
        lastChimeMs: Int64? = nil,
        crossings: Int = 0,
        vibrations: Int = 0,
        chimes: Int = 0
    ) {
        self.over = over
        self.overBy = overBy
        self.aboveSinceMs = aboveSinceMs
        self.lastChimeMs = lastChimeMs
        self.crossings = crossings
        self.vibrations = vibrations
        self.chimes = chimes
    }

    public func update(
        nowMs: Int64,
        speedMps: Double?,
        limitMps: Double?,
        unit: SpeedUnit,
        vibrate: Bool,
        chime: Bool
    ) -> SpeedAlert {
        guard let speedMps, let limitMps else { return quiet() }
        let shown = unit.display(speedMps)
        let limit = unit.display(limitMps)
        if over {
            if unit.fromMps(speedMps) < Double(limit - unit.alertHysteresis) {
                return quiet()
            }
            return SpeedAlert(
                over: true,
                overBy: max(0, shown - limit),
                aboveSinceMs: aboveSinceMs,
                lastChimeMs: lastChimeMs,
                crossings: crossings,
                vibrations: vibrations,
                chimes: chimes
            )
        }
        if shown <= limit {
            return SpeedAlert(
                over: false,
                overBy: overBy,
                aboveSinceMs: nil,
                lastChimeMs: lastChimeMs,
                crossings: crossings,
                vibrations: vibrations,
                chimes: chimes
            )
        }
        let since = aboveSinceMs ?? nowMs
        if nowMs - since < Self.triggerAfterMs {
            return SpeedAlert(
                over: false,
                overBy: overBy,
                aboveSinceMs: since,
                lastChimeMs: lastChimeMs,
                crossings: crossings,
                vibrations: vibrations,
                chimes: chimes
            )
        }
        let ring = chime && (lastChimeMs == nil || nowMs - (lastChimeMs ?? 0) >= Self.chimeIntervalMs)
        return SpeedAlert(
            over: true,
            overBy: shown - limit,
            aboveSinceMs: since,
            lastChimeMs: ring ? nowMs : lastChimeMs,
            crossings: crossings + 1,
            vibrations: vibrate ? vibrations + 1 : vibrations,
            chimes: ring ? chimes + 1 : chimes
        )
    }

    public func quiet() -> SpeedAlert {
        SpeedAlert(
            over: false,
            overBy: 0,
            aboveSinceMs: nil,
            lastChimeMs: lastChimeMs,
            crossings: crossings,
            vibrations: vibrations,
            chimes: chimes
        )
    }
}
