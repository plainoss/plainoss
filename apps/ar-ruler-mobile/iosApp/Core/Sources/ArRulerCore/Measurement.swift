import Foundation

public enum MeasurementMode: String, CaseIterable, Identifiable, Sendable, Codable {
    case distance = "DISTANCE"
    case path = "PATH"
    case area = "AREA"
    case angle = "ANGLE"

    public var id: String { rawValue }

    public var minimumPoints: Int {
        switch self {
        case .distance, .path: 2
        case .area, .angle: 3
        }
    }

    public var maximumPoints: Int? {
        switch self {
        case .angle: 3
        default: nil
        }
    }

    public var fallbackLabel: String {
        switch self {
        case .distance: "Distance"
        case .path: "Path"
        case .area: "Area"
        case .angle: "Angle"
        }
    }
}

/// Values use meters, square meters, or degrees. For grouped distances, value is the latest pair.
public struct MeasurementRecord: Identifiable, Equatable, Sendable {
    public let id: String
    public let timestamp: Int64
    public let mode: MeasurementMode
    public let value: Double
    public let unit: DistanceUnit
    public let angleUnit: AngleUnit
    public let points: [Point3D]
    public var label: String
    public let hasPhoto: Bool

    public init(
        id: String,
        timestamp: Int64,
        mode: MeasurementMode,
        value: Double,
        unit: DistanceUnit,
        angleUnit: AngleUnit,
        points: [Point3D],
        label: String = "",
        hasPhoto: Bool = false
    ) {
        self.id = id
        self.timestamp = timestamp
        self.mode = mode
        self.value = value
        self.unit = unit
        self.angleUnit = angleUnit
        self.points = points
        self.label = label
        self.hasPhoto = hasPhoto
    }

    public var formatted: String {
        formatMeasurements(mode: mode, points: points, value: value, unit: unit, angleUnit: angleUnit)
    }
}

/// Pure measurement state shared across Android and iOS presentation layers.
public struct MeasurementSnapshot: Equatable, Sendable {
    public let mode: MeasurementMode
    public let points: [Point3D]
    public let areaClosed: Bool

    public init(mode: MeasurementMode = .distance, points: [Point3D] = [], areaClosed: Bool = false) {
        self.mode = mode
        self.points = points
        self.areaClosed = areaClosed
    }

    public var isReady: Bool {
        points.count >= mode.minimumPoints && points.allSatisfy(\.isFinite)
    }

    public var isComplete: Bool {
        (mode == .distance && points.count >= 2 && points.count % 2 == 0)
            || (mode == .area && areaClosed)
            || (mode.maximumPoints.map { points.count >= $0 } ?? false)
    }

    public var canCloseArea: Bool {
        mode == .area && isReady && !areaClosed
    }

    public var canSave: Bool {
        isReady
            && (mode != .area || areaClosed)
            && (mode != .distance || points.count % 2 == 0)
    }

    public var value: Double {
        guard isReady else { return 0.0 }
        switch mode {
        case .distance: return segments.last?.length ?? 0.0
        case .path: return pathLength3D(points)
        case .area: return polygonArea3D(points)
        case .angle: return angleBetween3D(points[0], points[1], points[2])
        }
    }

    public var segments: [MeasuredSegment] {
        measuredSegments(mode: mode, points: points)
    }

    public var perimeter: Double {
        perimeter3D(points)
    }

    public func formatted(unit: DistanceUnit = .meters, angleUnit: AngleUnit = .degrees) -> String {
        formatMeasurements(mode: mode, points: points, value: value, unit: unit, angleUnit: angleUnit)
    }

    public func withMode(_ mode: MeasurementMode) -> MeasurementSnapshot {
        self.mode == mode ? self : MeasurementSnapshot(mode: mode)
    }

    public func addPoint(_ point: Point3D, snap: Bool = false) -> MeasurementSnapshot {
        guard point.isFinite else { return self }
        let nextPoint = snap ? snapToGrid(point) : point
        let nextPoints = (isComplete && mode != .distance) ? [nextPoint] : points + [nextPoint]
        return MeasurementSnapshot(mode: mode, points: nextPoints, areaClosed: false)
    }

    public func closeArea() -> MeasurementSnapshot {
        canCloseArea ? MeasurementSnapshot(mode: mode, points: points, areaClosed: true) : self
    }

    public func movePoint(at index: Int, to point: Point3D, snap: Bool = false) -> MeasurementSnapshot {
        guard points.indices.contains(index), point.isFinite else { return self }
        let moved = snap ? snapToGrid(point) : point
        var updated = points
        updated[index] = moved
        return MeasurementSnapshot(mode: mode, points: updated, areaClosed: areaClosed)
    }

    public func undo() -> MeasurementSnapshot {
        if mode == .area && areaClosed {
            return MeasurementSnapshot(mode: mode, points: points, areaClosed: false)
        }
        return MeasurementSnapshot(mode: mode, points: Array(points.dropLast()), areaClosed: areaClosed)
    }

    public func clear() -> MeasurementSnapshot {
        (points.isEmpty && !areaClosed) ? self : MeasurementSnapshot(mode: mode)
    }
}

public struct MeasuredSegment: Equatable, Sendable {
    public let startIndex: Int
    public let endIndex: Int
    public let length: Double

    public init(startIndex: Int, endIndex: Int, length: Double) {
        self.startIndex = startIndex
        self.endIndex = endIndex
        self.length = length
    }
}

public func measuredSegments(mode: MeasurementMode, points: [Point3D]) -> [MeasuredSegment] {
    guard mode == .distance || mode == .path, points.count >= 2 else { return [] }
    let step = (mode == .distance) ? 2 : 1
    var result: [MeasuredSegment] = []
    var index = 0
    while index < points.count - 1 {
        result.append(
            MeasuredSegment(
                startIndex: index,
                endIndex: index + 1,
                length: distance3D(points[index], points[index + 1])
            )
        )
        index += step
    }
    return result
}

private func formatMeasurements(
    mode: MeasurementMode,
    points: [Point3D],
    value: Double,
    unit: DistanceUnit,
    angleUnit: AngleUnit
) -> String {
    let distances = (mode == .distance) ? measuredSegments(mode: mode, points: points) : []
    if distances.count > 1 {
        return distances.enumerated().map { index, segment in
            "\(index + 1): \(formatDistance(segment.length, unit: unit))"
        }.joined(separator: " · ")
    }
    return formatMeasurement(mode: mode, value: value, unit: unit, angleUnit: angleUnit)
}

private func formatMeasurement(
    mode: MeasurementMode,
    value: Double,
    unit: DistanceUnit,
    angleUnit: AngleUnit
) -> String {
    switch mode {
    case .distance, .path: formatDistance(value, unit: unit)
    case .area: formatArea(value, unit: unit)
    case .angle: formatAngle(value, unit: angleUnit)
    }
}

public struct MeasurementPreset: Identifiable, Sendable {
    public let id: String
    public let label: String
    public let mode: MeasurementMode
    public let points: [Point3D]

    public init(id: String, label: String, mode: MeasurementMode, points: [Point3D]) {
        self.id = id
        self.label = label
        self.mode = mode
        self.points = points
    }

    public func snapshot() -> MeasurementSnapshot {
        MeasurementSnapshot(mode: mode, points: points).closeArea()
    }
}

public enum MeasurementPresets {
    public static let room = MeasurementPreset(
        id: "room",
        label: "Room · 4 × 3 m",
        mode: .area,
        points: [
            .zero,
            Point3D(x: 4.0, y: 0.0, z: 0.0),
            Point3D(x: 4.0, y: 0.0, z: 3.0),
            Point3D(x: 0.0, y: 0.0, z: 3.0),
        ]
    )
    public static let desk = MeasurementPreset(
        id: "desk",
        label: "Desk · 1.6 × 0.8 m",
        mode: .area,
        points: [
            .zero,
            Point3D(x: 1.6, y: 0.0, z: 0.0),
            Point3D(x: 1.6, y: 0.0, z: 0.8),
            Point3D(x: 0.0, y: 0.0, z: 0.8),
        ]
    )
    public static let triangle = MeasurementPreset(
        id: "triangle",
        label: "Triangle · 3–4–5 m",
        mode: .area,
        points: [
            .zero,
            Point3D(x: 3.0, y: 0.0, z: 0.0),
            Point3D(x: 0.0, y: 0.0, z: 4.0),
        ]
    )
    public static let sloped = MeasurementPreset(
        id: "sloped",
        label: "Roof slope · 45°",
        mode: .angle,
        points: [
            Point3D(x: 3.0, y: 0.0, z: 0.0),
            .zero,
            Point3D(x: 3.0, y: 3.0, z: 0.0),
        ]
    )
    public static let all: [MeasurementPreset] = [room, desk, triangle, sloped]
}
