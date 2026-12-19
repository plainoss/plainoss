import Foundation

public struct MotionDetector: Sendable, Equatable {
    public static let startMps = 1.4
    public static let startFixes = 2
    public static let stopMps = 0.8
    public static let stopAfterMs: Int64 = 5_000

    public let moving: Bool
    public let fastStreak: Int
    public let slowSinceMs: Int64?

    public init(moving: Bool = false, fastStreak: Int = 0, slowSinceMs: Int64? = nil) {
        self.moving = moving
        self.fastStreak = fastStreak
        self.slowSinceMs = slowSinceMs
    }

    public func update(elapsedMs: Int64, speedMps: Double) -> MotionDetector {
        if moving {
            if speedMps >= Self.stopMps {
                return MotionDetector(moving: true)
            } else if let slowSinceMs {
                if elapsedMs - slowSinceMs >= Self.stopAfterMs {
                    return MotionDetector(moving: false)
                }
                return self
            } else {
                return MotionDetector(moving: true, fastStreak: fastStreak, slowSinceMs: elapsedMs)
            }
        } else {
            let streak = speedMps > Self.startMps ? fastStreak + 1 : 0
            if streak >= Self.startFixes {
                return MotionDetector(moving: true)
            }
            return MotionDetector(moving: false, fastStreak: streak, slowSinceMs: nil)
        }
    }
}
