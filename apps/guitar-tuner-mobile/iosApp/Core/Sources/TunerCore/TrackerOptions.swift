import Foundation

/// Optional noise-robustness stages of `PitchTracker`.
public struct TrackerOptions: Equatable, Sendable {
    public var learnRoom: Bool
    public var roomGuardDb: Double
    public var roomSteadyDb: Double
    public var oversubtract: Double
    public var minEnergyLeft: Double
    public var preferTargets: Bool
    public var offTargetConfirmHops: Int
    public var startConfirmHops: Int
    public var stringLead: Bool
    public var leadStart: Double
    public var leadAgree: Double
    public var leadKeep: Double

    public init(
        learnRoom: Bool = false,
        roomGuardDb: Double = 0.0,
        roomSteadyDb: Double = 0.0,
        oversubtract: Double = 1.0,
        minEnergyLeft: Double = 0.05,
        preferTargets: Bool = false,
        offTargetConfirmHops: Int = 0,
        startConfirmHops: Int = 1,
        stringLead: Bool = false,
        leadStart: Double = 0.6,
        leadAgree: Double = 0.1,
        leadKeep: Double = 0.1
    ) {
        self.learnRoom = learnRoom
        self.roomGuardDb = roomGuardDb
        self.roomSteadyDb = roomSteadyDb
        self.oversubtract = oversubtract
        self.minEnergyLeft = minEnergyLeft
        self.preferTargets = preferTargets
        self.offTargetConfirmHops = offTargetConfirmHops
        self.startConfirmHops = startConfirmHops
        self.stringLead = stringLead
        self.leadStart = leadStart
        self.leadAgree = leadAgree
        self.leadKeep = leadKeep
    }

    public static let `default` = TrackerOptions()

    public static let recommended = TrackerOptions(
        learnRoom: true,
        roomGuardDb: 6.0,
        roomSteadyDb: 1.5,
        preferTargets: true,
        offTargetConfirmHops: 5
    )

    public static let stringLed: TrackerOptions = {
        var o = recommended
        o.stringLead = true
        return o
    }()

    public static let startCents: Double = 20.0
    public static let roomRunSeconds: Double = 0.4
}
