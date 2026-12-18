import Foundation

public enum HowlDetector {
    public static let sampleRate = 16_000
    public static let fftSize = 1_024
    public static let hopSamples = 160
    public static let minFreqHz: Float = 200
    public static let maxFreqHz: Float = 7_000
    public static let maxPeaks = 5
    public static let pnprDb: Float = 15
    public static let harmonicDb: Float = 12
    public static let maxMisses = 8
    public static let settleMs: Int64 = 70
    public static let minHeldMs: Int64 = 800
    public static let riseWindowMs: Int64 = 2_000
    public static let riseDb: Float = 6
    public static let risePnprDb: Float = 22
    public static let steadyMs: Int64 = 1_000
    public static let steadyPnprDb: Float = 30
    public static let repeatMs: Int64 = 1_000
}

public final class HowlGuard {
    public static let firstCutDb: Float = 12
    public static let stepDb: Float = 6
    public static let maxCutDb: Float = 30
    public static let cappedGain: Float = 1
    public static let graceMs: Int64 = 2_000
    public static let holdMs: Int64 = 30_000
    public static let rampMs: Int64 = 10_000
    public static let recurMs: Int64 = 2 * 60_000

    private var depthDb: Float = 0
    private var lastHowlAt: Int64 = Int64.min / 2
    private var lastCutAt: Int64 = Int64.min / 2
    public private(set) var cutDb: Float = 0

    public init() {}

    public var active: Bool { cutDb > 0 }

    @discardableResult
    public func onHowl(nowMs: Int64) -> Bool {
        if nowMs - lastCutAt < Self.graceMs { return false }
        if nowMs - lastHowlAt < Self.recurMs {
            depthDb = min(Self.maxCutDb, max(depthDb, Self.firstCutDb) + Self.stepDb)
        } else {
            depthDb = Self.firstCutDb
        }
        lastHowlAt = nowMs
        lastCutAt = nowMs
        cutDb = depthDb
        return true
    }

    @discardableResult
    public func tick(nowMs: Int64) -> Bool {
        guard active else { return false }
        let since = nowMs - lastHowlAt - Self.holdMs
        if since < 0 { return false }
        let next = depthDb * (1 - Float(since) / Float(Self.rampMs))
        cutDb = next <= 0 ? 0 : next
        return true
    }

    public func restore() {
        cutDb = 0
    }

    public func apply(gain: Float) -> Float {
        guard active else { return gain }
        return min(gain * pow(10, -cutDb / 20), Self.cappedGain)
    }
}
