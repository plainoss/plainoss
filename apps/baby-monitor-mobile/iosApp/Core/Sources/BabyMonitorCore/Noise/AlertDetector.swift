import Foundation

public final class AlertDetector {
    public static let windowMs: Int64 = 500
    public static let cryThreshold: Float = 0.2
    public static let crySpreadMs: Int64 = 1_500
    public static let cryWithinMs: Int64 = 2_500
    public static let babyThreshold: Float = 0.15
    public static let louderDb: Float = 15.0
    public static let need = 2
    public static let of = 3
    public static let quietToEndMs: Int64 = 8_000
    public static let stirMs: Int64 = 3_000
    private static let keepMs: Int64 = 3_000

    public enum Change: String, Equatable, Sendable {
        case started = "STARTED"
        case ended = "ENDED"
    }

    private struct Window {
        let at: Int64
        let cry: Bool
        let baby: Bool
    }

    public var mode: AlertMode
    public private(set) var alerting = false

    private var recent: [Window] = []
    private var seconds: [Bool] = []
    private var lastHitAt: Int64 = Int64.min / 2
    private var lastStirAt: Int64 = Int64.min / 2
    private var now: Int64 = 0

    public init(mode: AlertMode = .crying) {
        self.mode = mode
    }

    public var state: SessionState {
        if alerting { return .alert }
        if now - lastStirAt < Self.stirMs { return .stirring }
        return .quiet
    }

    public func add(scores: ClassifierScores, newSeconds: [Float], nowMs: Int64) -> Change? {
        add(cry: scores.cry, baby: scores.baby, newSeconds: newSeconds, nowMs: nowMs)
    }

    public func add(cry: Float, baby: Float, newSeconds: [Float], nowMs: Int64) -> Change? {
        now = nowMs
        let w = Window(at: nowMs, cry: cry >= Self.cryThreshold, baby: baby >= Self.babyThreshold)
        recent.append(w)
        while let first = recent.first, nowMs - first.at > Self.keepMs {
            recent.removeFirst()
        }
        for above in newSeconds {
            seconds.append(above >= Self.louderDb)
            while seconds.count > Self.of {
                seconds.removeFirst()
            }
        }
        let hit: Bool
        switch mode {
        case .crying:
            hit = w.cry
        case .babySounds:
            hit = w.cry || w.baby
        case .anySound:
            hit = newSeconds.contains { $0 >= Self.louderDb }
        }
        if hit { lastHitAt = nowMs }
        if hit || (mode == .anySound && newSeconds.contains { $0 >= Self.louderDb / 2 }) {
            lastStirAt = nowMs
        }
        if !alerting && starts() {
            alerting = true
            return .started
        }
        if alerting && nowMs - lastHitAt >= Self.quietToEndMs {
            alerting = false
            recent.removeAll()
            seconds.removeAll()
            return .ended
        }
        return nil
    }

    private func starts() -> Bool {
        switch mode {
        case .crying:
            return crySpread()
        case .babySounds:
            return crySpread() || babySecondApart()
        case .anySound:
            return seconds.filter { $0 }.count >= Self.need
        }
    }

    private func crySpread() -> Bool {
        let hits = recent.filter { $0.cry && now - $0.at <= Self.cryWithinMs }
        guard let first = hits.first, let last = hits.last, hits.count >= 2 else { return false }
        return last.at - first.at >= Self.crySpreadMs
    }

    private func babySecondApart() -> Bool {
        let count = (0..<Self.of).filter { k in
            recent.contains { abs(now - Int64(k) * 1_000 - $0.at) < Self.windowMs / 2 && $0.baby }
        }.count
        return count >= Self.need
    }
}
