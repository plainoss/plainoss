import Foundation

/// Homogeneous clip coordinates, before perspective division.
public struct ClipPoint: Equatable, Sendable {
    public let x: Double
    public let y: Double
    public let z: Double
    public let w: Double

    public init(x: Double, y: Double, z: Double, w: Double) {
        self.x = x
        self.y = y
        self.z = z
        self.w = w
    }

    public var isFinite: Bool {
        x.isFinite && y.isFinite && z.isFinite && w.isFinite
    }

    fileprivate func divided(by scale: Double) -> ClipPoint {
        ClipPoint(x: x / scale, y: y / scale, z: z / scale, w: w / scale)
    }

    fileprivate var planeDistances: [Double] {
        [w + x, w - x, w + y, w - y, w + z, w - z]
    }

    fileprivate func planeDistance(_ plane: Int) -> Double {
        switch plane {
        case 0: w + x
        case 1: w - x
        case 2: w + y
        case 3: w - y
        case 4: w + z
        default: w - z
        }
    }
}

/// Pixel coordinates with the origin at the viewport's top-left corner.
public struct ViewportPoint: Equatable, Sendable {
    public let x: Double
    public let y: Double

    public init(x: Double, y: Double) {
        self.x = x
        self.y = y
    }
}

public struct ViewportSegment: Equatable, Sendable {
    public let start: ViewportPoint
    public let end: ViewportPoint

    public init(start: ViewportPoint, end: ViewportPoint) {
        self.start = start
        self.end = end
    }
}

/// Applies a column-major 4×4 view-projection matrix to a world-space point.
public func clipSpacePoint(_ point: Point3D, matrix: [Float]) -> ClipPoint? {
    guard point.isFinite, matrix.count == 16, matrix.allSatisfy(\.isFinite) else { return nil }
    let clip = ClipPoint(
        x: Double(matrix[0]) * point.x + Double(matrix[4]) * point.y + Double(matrix[8]) * point.z + Double(matrix[12]),
        y: Double(matrix[1]) * point.x + Double(matrix[5]) * point.y + Double(matrix[9]) * point.z + Double(matrix[13]),
        z: Double(matrix[2]) * point.x + Double(matrix[6]) * point.y + Double(matrix[10]) * point.z + Double(matrix[14]),
        w: Double(matrix[3]) * point.x + Double(matrix[7]) * point.y + Double(matrix[11]) * point.z + Double(matrix[15])
    )
    return clip.isFinite ? clip : nil
}

/// Strict point visibility for markers: all six clip planes must contain the point.
public func projectToViewport(_ point: ClipPoint, width: Int, height: Int) -> ViewportPoint? {
    guard point.isFinite, point.w > 0.0, width > 0, height > 0 else { return nil }
    guard (-point.w...point.w).contains(point.x),
          (-point.w...point.w).contains(point.y),
          (-point.w...point.w).contains(point.z) else {
        return nil
    }
    return viewportPoint(point, width: width, height: height)
}

/// Clips the original 3D segment to -w ≤ x, y, z ≤ w before dividing by w.
public func clipSegmentToViewport(
    _ a: ClipPoint,
    _ b: ClipPoint,
    width: Int,
    height: Int
) -> ViewportSegment? {
    guard a.isFinite, b.isFinite, width > 0, height > 0 else { return nil }
    guard !(a.w <= 0.0 && b.w <= 0.0) else { return nil }

    let scale = max(abs(a.x), abs(a.y), abs(a.z), abs(a.w), abs(b.x), abs(b.y), abs(b.z), abs(b.w))
    guard scale != 0.0 else { return nil }
    let start = a.divided(by: scale)
    let end = b.divided(by: scale)
    let startDistances = start.planeDistances
    let endDistances = end.planeDistances
    var entering = 0.0
    var leaving = 1.0
    for index in 0..<6 {
        let from = startDistances[index]
        let to = endDistances[index]
        if from < 0.0 && to < 0.0 { return nil }
        if from < 0.0 {
            entering = max(entering, from / (from - to))
        } else if to < 0.0 {
            leaving = min(leaving, from / (from - to))
        }
        if entering > leaving { return nil }
    }
    let clippedStart = interpolate(start, end, fraction: entering)
    let clippedEnd = interpolate(start, end, fraction: leaving)
    guard let vpStart = viewportPoint(clippedStart, width: width, height: height),
          let vpEnd = viewportPoint(clippedEnd, width: width, height: height) else {
        return nil
    }
    return ViewportSegment(start: vpStart, end: vpEnd)
}

/// Clips an ordered polygon against all six homogeneous frustum planes before perspective divide.
public func clipPolygonToViewport(_ points: [ClipPoint], width: Int, height: Int) -> [ViewportPoint] {
    guard points.count >= 3, width > 0, height > 0, points.allSatisfy(\.isFinite) else {
        return []
    }
    guard points.contains(where: { $0.w > 0.0 }) else { return [] }
    let scale = points.map { max(abs($0.x), abs($0.y), abs($0.z), abs($0.w)) }.max() ?? 0.0
    guard scale != 0.0 else { return [] }
    var polygon = points.map { $0.divided(by: scale) }
    for plane in 0...5 {
        guard !polygon.isEmpty else { return [] }
        var clipped: [ClipPoint] = []
        func append(_ point: ClipPoint) {
            if clipped.last != point { clipped.append(point) }
        }
        var previous = polygon[polygon.count - 1]
        var previousDistance = previous.planeDistance(plane)
        for current in polygon {
            let currentDistance = current.planeDistance(plane)
            let previousInside = previousDistance >= 0.0
            let currentInside = currentDistance >= 0.0
            if previousInside != currentInside {
                append(
                    interpolate(
                        previous,
                        current,
                        fraction: previousDistance / (previousDistance - currentDistance)
                    )
                )
            }
            if currentInside { append(current) }
            previous = current
            previousDistance = currentDistance
        }
        if clipped.count > 1 && clipped.first == clipped.last {
            clipped.removeLast()
        }
        polygon = clipped
    }
    var result: [ViewportPoint] = []
    for point in polygon {
        guard let projected = viewportPoint(point, width: width, height: height) else { return [] }
        if result.last != projected { result.append(projected) }
    }
    if result.count > 1 && result.first == result.last {
        result.removeLast()
    }
    return result.count >= 3 ? result : []
}

private func interpolate(_ a: ClipPoint, _ b: ClipPoint, fraction: Double) -> ClipPoint {
    let remaining = 1.0 - fraction
    return ClipPoint(
        x: a.x * remaining + b.x * fraction,
        y: a.y * remaining + b.y * fraction,
        z: a.z * remaining + b.z * fraction,
        w: a.w * remaining + b.w * fraction
    )
}

private func viewportPoint(_ point: ClipPoint, width: Int, height: Int) -> ViewportPoint? {
    guard point.isFinite, point.w > 0.0 else { return nil }
    let x = point.x / point.w
    let y = point.y / point.w
    guard x.isFinite, y.isFinite else { return nil }
    let clampedX = min(1.0, max(-1.0, x))
    let clampedY = min(1.0, max(-1.0, y))
    return ViewportPoint(
        x: (clampedX + 1.0) * Double(width) / 2.0,
        y: (1.0 - clampedY) * Double(height) / 2.0
    )
}
