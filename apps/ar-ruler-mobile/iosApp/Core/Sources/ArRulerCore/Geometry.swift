import Foundation

/// Coordinates in meters in the platform AR session's world coordinate system.
public struct Point3D: Equatable, Hashable, Sendable, Codable {
    public let x: Double
    public let y: Double
    public let z: Double

    public init(x: Double, y: Double, z: Double) {
        self.x = x
        self.y = y
        self.z = z
    }

    public var isFinite: Bool {
        x.isFinite && y.isFinite && z.isFinite
    }

    public static let zero = Point3D(x: 0.0, y: 0.0, z: 0.0)
}

public struct BoundingBox3D: Equatable, Sendable {
    public let min: Point3D
    public let max: Point3D
    public let dimensions: Point3D

    public init(min: Point3D, max: Point3D, dimensions: Point3D) {
        self.min = min
        self.max = max
        self.dimensions = dimensions
    }
}

public func distance3D(_ a: Point3D, _ b: Point3D) -> Double {
    precondition(a.isFinite && b.isFinite, "Coordinates must be finite")
    return hypot(hypot(b.x - a.x, b.y - a.y), b.z - a.z)
}

public func pathLength3D(_ points: [Point3D]) -> Double {
    precondition(points.allSatisfy(\.isFinite), "Coordinates must be finite")
    var sum = CompensatedSum()
    guard points.count >= 2 else { return 0.0 }
    for index in 1..<points.count {
        sum.add(distance3D(points[index - 1], points[index]))
    }
    return sum.value
}

/// Includes the closing segment from the last point to the first point.
public func perimeter3D(_ points: [Point3D]) -> Double {
    guard points.count >= 2 else { return 0.0 }
    return pathLength3D(points) + distance3D(points[points.count - 1], points[0])
}

/// Vector area of an ordered, planar polygon, in square meters.
public func polygonArea3D(_ points: [Point3D]) -> Double {
    precondition(points.allSatisfy(\.isFinite), "Coordinates must be finite")
    guard points.count >= 3 else { return 0.0 }
    let origin = points[0]
    var x = CompensatedSum()
    var y = CompensatedSum()
    var z = CompensatedSum()
    for index in 1..<(points.count - 1) {
        let a = vectorSubtract(points[index], origin)
        let b = vectorSubtract(points[index + 1], origin)
        let cross = crossProduct3D(a, b)
        x.add(cross.x)
        y.add(cross.y)
        z.add(cross.z)
    }
    return hypot(hypot(x.value, y.value), z.value) / 2.0
}

/// Angle A–B–C, with vertex B. Coincident endpoints produce a zero angle.
public func angleBetween3D(
    _ a: Point3D,
    _ b: Point3D,
    _ c: Point3D,
    unit: AngleUnit = .degrees
) -> Double {
    precondition(a.isFinite && b.isFinite && c.isFinite, "Coordinates must be finite")
    let first = vectorSubtract(a, b)
    let second = vectorSubtract(c, b)
    let firstMagnitude = vectorMagnitude3D(first)
    let secondMagnitude = vectorMagnitude3D(second)
    if firstMagnitude == 0.0 || secondMagnitude == 0.0 { return 0.0 }
    let firstUnit = Point3D(
        x: first.x / firstMagnitude,
        y: first.y / firstMagnitude,
        z: first.z / firstMagnitude
    )
    let secondUnit = Point3D(
        x: second.x / secondMagnitude,
        y: second.y / secondMagnitude,
        z: second.z / secondMagnitude
    )
    let cosine = min(1.0, max(-1.0, dotProduct3D(firstUnit, secondUnit)))
    let sine = vectorMagnitude3D(crossProduct3D(firstUnit, secondUnit))
    let radians = atan2(sine, cosine)
    return unit == .radians ? radians : radians * 180.0 / .pi
}

public func vectorSubtract(_ a: Point3D, _ b: Point3D) -> Point3D {
    Point3D(x: a.x - b.x, y: a.y - b.y, z: a.z - b.z)
}

public func vectorAdd(_ a: Point3D, _ b: Point3D) -> Point3D {
    Point3D(x: a.x + b.x, y: a.y + b.y, z: a.z + b.z)
}

public func dotProduct3D(_ a: Point3D, _ b: Point3D) -> Double {
    a.x * b.x + a.y * b.y + a.z * b.z
}

public func crossProduct3D(_ a: Point3D, _ b: Point3D) -> Point3D {
    Point3D(
        x: a.y * b.z - a.z * b.y,
        y: a.z * b.x - a.x * b.z,
        z: a.x * b.y - a.y * b.x
    )
}

public func vectorMagnitude3D(_ vector: Point3D) -> Double {
    hypot(hypot(vector.x, vector.y), vector.z)
}

public func vectorNormalize3D(_ vector: Point3D) -> Point3D {
    precondition(vector.isFinite, "Coordinates must be finite")
    let magnitude = vectorMagnitude3D(vector)
    if magnitude == 0.0 { return .zero }
    return Point3D(x: vector.x / magnitude, y: vector.y / magnitude, z: vector.z / magnitude)
}

public func midpoint3D(_ a: Point3D, _ b: Point3D) -> Point3D {
    Point3D(
        x: a.x / 2.0 + b.x / 2.0,
        y: a.y / 2.0 + b.y / 2.0,
        z: a.z / 2.0 + b.z / 2.0
    )
}

public func centroid3D(_ points: [Point3D]) -> Point3D {
    precondition(points.allSatisfy(\.isFinite), "Coordinates must be finite")
    guard !points.isEmpty else { return .zero }
    let count = Double(points.count)
    var x = CompensatedSum()
    var y = CompensatedSum()
    var z = CompensatedSum()
    for point in points {
        x.add(point.x / count)
        y.add(point.y / count)
        z.add(point.z / count)
    }
    return Point3D(x: x.value, y: y.value, z: z.value)
}

public func boundingBox3D(_ points: [Point3D]) -> BoundingBox3D {
    precondition(points.allSatisfy(\.isFinite), "Coordinates must be finite")
    guard let first = points.first else {
        return BoundingBox3D(min: .zero, max: .zero, dimensions: .zero)
    }
    var minX = first.x, minY = first.y, minZ = first.z
    var maxX = first.x, maxY = first.y, maxZ = first.z
    for point in points.dropFirst() {
        minX = Swift.min(minX, point.x)
        minY = Swift.min(minY, point.y)
        minZ = Swift.min(minZ, point.z)
        maxX = Swift.max(maxX, point.x)
        maxY = Swift.max(maxY, point.y)
        maxZ = Swift.max(maxZ, point.z)
    }
    let minPoint = Point3D(x: minX, y: minY, z: minZ)
    let maxPoint = Point3D(x: maxX, y: maxY, z: maxZ)
    return BoundingBox3D(min: minPoint, max: maxPoint, dimensions: vectorSubtract(maxPoint, minPoint))
}

/// Optional manual/practice grid aid; physical AR anchors retain their measured position.
public func snapToGrid(_ point: Point3D, spacingMeters: Double = 0.5) -> Point3D {
    precondition(point.isFinite, "Coordinates must be finite")
    precondition(spacingMeters.isFinite && spacingMeters > 0.0, "Grid spacing must be positive and finite")
    return Point3D(
        x: (point.x / spacingMeters).rounded(.toNearestOrEven) * spacingMeters,
        y: (point.y / spacingMeters).rounded(.toNearestOrEven) * spacingMeters,
        z: (point.z / spacingMeters).rounded(.toNearestOrEven) * spacingMeters
    )
}

/// Kahan accumulation preserves small segments when measuring long paths.
private struct CompensatedSum {
    private(set) var value: Double = 0.0
    private var correction: Double = 0.0

    mutating func add(_ input: Double) {
        let adjusted = input - correction
        let sum = value + adjusted
        correction = (sum - value) - adjusted
        value = sum
    }
}
