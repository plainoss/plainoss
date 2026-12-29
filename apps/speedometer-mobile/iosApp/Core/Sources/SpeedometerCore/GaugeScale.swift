import Foundation

public struct GaugeTick: Sendable, Equatable {
    public let value: Int
    public let major: Bool
    public let labelled: Bool

    public var label: String? { labelled ? String(value) : nil }

    public init(value: Int, major: Bool, labelled: Bool) {
        self.value = value
        self.major = major
        self.labelled = labelled
    }
}

public struct GaugeScale: Sendable, Equatable {
    public static let headroom = 1.1

    public let unit: SpeedUnit
    public let fullScale: Int
    public let minorStep: Int
    public let majorStep: Int
    public let labelStep: Int

    public init(unit: SpeedUnit, fullScale: Int, minorStep: Int, majorStep: Int, labelStep: Int) {
        precondition(
            fullScale > 0 && minorStep > 0 && majorStep % minorStep == 0 && labelStep % majorStep == 0,
            "Inconsistent gauge scale"
        )
        self.unit = unit
        self.fullScale = fullScale
        self.minorStep = minorStep
        self.majorStep = majorStep
        self.labelStep = labelStep
    }

    public var ticks: [GaugeTick] {
        stride(from: 0, through: fullScale, by: minorStep).map { v in
            GaugeTick(value: v, major: v % majorStep == 0, labelled: v % labelStep == 0)
        }
    }

    public func fraction(_ mps: Double) -> Double {
        min(max(unit.fromMps(mps) / Double(fullScale), 0.0), 1.0)
    }

    private struct Step {
        let full: Int
        let minor: Int
        let major: Int
        let label: Int
    }

    private static func ladder(for unit: SpeedUnit) -> [Step] {
        switch unit {
        case .kmh:
            [Step(full: 60, minor: 2, major: 10, label: 10),
             Step(full: 120, minor: 5, major: 10, label: 20),
             Step(full: 200, minor: 5, major: 10, label: 20),
             Step(full: 300, minor: 10, major: 50, label: 50)]
        case .mph:
            [Step(full: 40, minor: 1, major: 5, label: 10),
             Step(full: 80, minor: 2, major: 10, label: 10),
             Step(full: 120, minor: 5, major: 10, label: 20),
             Step(full: 200, minor: 5, major: 20, label: 40)]
        case .knots:
            [Step(full: 30, minor: 1, major: 5, label: 5),
             Step(full: 60, minor: 2, major: 10, label: 10),
             Step(full: 100, minor: 5, major: 10, label: 20),
             Step(full: 160, minor: 5, major: 20, label: 40)]
        }
    }

    public static func fullScales(for unit: SpeedUnit) -> [Int] {
        ladder(for: unit).map(\.full)
    }

    public static func of(unit: SpeedUnit, fullScale: Int) -> GaugeScale {
        guard let s = ladder(for: unit).first(where: { $0.full == fullScale }) else {
            fatalError("No \(fullScale) \(unit.symbol) scale")
        }
        return GaugeScale(unit: unit, fullScale: s.full, minorStep: s.minor, majorStep: s.major, labelStep: s.label)
    }

    public static func forSpeeds(unit: SpeedUnit, recentMaxMps: Double, limitMps: Double? = nil) -> GaugeScale {
        let need = unit.fromMps(max(recentMaxMps, limitMps ?? 0.0, 0.0)) * headroom
        let steps = ladder(for: unit)
        let s = steps.first(where: { Double($0.full) >= need }) ?? steps.last!
        return GaugeScale(unit: unit, fullScale: s.full, minorStep: s.minor, majorStep: s.major, labelStep: s.label)
    }
}
