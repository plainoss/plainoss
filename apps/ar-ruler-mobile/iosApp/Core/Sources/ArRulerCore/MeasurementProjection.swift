import Foundation

/// Unobscured camera region in the original viewport's pixel coordinates.
public struct ViewportRect: Equatable, Sendable {
    public let left: Double
    public let top: Double
    public let right: Double
    public let bottom: Double

    public init(left: Double, top: Double, right: Double, bottom: Double) {
        self.left = left
        self.top = top
        self.right = right
        self.bottom = bottom
    }

    public var isValid: Bool {
        left.isFinite && top.isFinite && right.isFinite && bottom.isFinite
            && right > left && bottom > top
            && (right - left).isFinite && (bottom - top).isFinite
    }

    public func contains(_ point: ViewportPoint) -> Bool {
        isValid && point.x.isFinite && point.y.isFinite
            && (left...right).contains(point.x)
            && (top...bottom).contains(point.y)
    }
}

public struct MeasurementSegment: Equatable, Sendable {
    public let start: ViewportPoint
    public let end: ViewportPoint
    public let isPreview: Bool
    public let startIndex: Int
    public let endIndex: Int

    public init(
        start: ViewportPoint,
        end: ViewportPoint,
        isPreview: Bool = false,
        startIndex: Int = 0,
        endIndex: Int = 1
    ) {
        self.start = start
        self.end = end
        self.isPreview = isPreview
        self.startIndex = startIndex
        self.endIndex = endIndex
    }
}

public struct MeasurementProjection: Equatable, Sendable {
    public let points: [ViewportPoint?]
    public let segments: [MeasurementSegment]
    public let isOutsideView: Bool
    public let isEdgeOn: Bool
    public let fillPolygon: [ViewportPoint]

    public init(
        points: [ViewportPoint?],
        segments: [MeasurementSegment],
        isOutsideView: Bool,
        isEdgeOn: Bool,
        fillPolygon: [ViewportPoint] = []
    ) {
        self.points = points
        self.segments = segments
        self.isOutsideView = isOutsideView
        self.isEdgeOn = isEdgeOn
        self.fillPolygon = fillPolygon
    }
}

private struct ProjectionEdge {
    let start: Int
    let end: Int
    let preview: Bool
}

public func projectMeasurement(
    mode: MeasurementMode,
    points: [ClipPoint?],
    width: Int,
    height: Int,
    target: ClipPoint? = nil,
    preview: Bool = false,
    selectedPointIndex: Int? = nil,
    viewingArea: ViewportRect? = nil,
    minimumLengthPixels: Double = 4.0,
    areaClosed: Bool = false
) -> MeasurementProjection {
    let area = viewingArea ?? ViewportRect(left: 0, top: 0, right: Double(width), bottom: Double(height))
    var effectivePoints = points
    let selected = selectedPointIndex.flatMap { points.indices.contains($0) ? $0 : nil }
    let replacing = preview && selected != nil && target != nil
    if replacing, let sel = selected, let tgt = target {
        effectivePoints[sel] = tgt
    }

    let complete =
        (mode == .distance && points.count % 2 == 0)
        || (mode == .area && areaClosed)
        || (mode.maximumPoints.map { points.count >= $0 } ?? false)
    let appending =
        preview && selectedPointIndex == nil && target != nil && !points.isEmpty && !complete

    var edges: [ProjectionEdge] = []
    let step = (mode == .distance) ? 2 : 1
    var index = 0
    while index < points.count - 1 {
        let isPrev = replacing && (selected == index || selected == index + 1)
        edges.append(ProjectionEdge(start: index, end: index + 1, preview: isPrev))
        index += step
    }
    if mode == .area && points.count >= 3 && !appending {
        let isPrev = !areaClosed || (replacing && (selected == 0 || selected == points.count - 1))
        edges.append(ProjectionEdge(start: points.count - 1, end: 0, preview: isPrev))
    }

    if appending, let tgt = target {
        effectivePoints.append(tgt)
        let targetIndex = effectivePoints.count - 1
        edges.append(ProjectionEdge(start: points.count - 1, end: targetIndex, preview: true))
        if mode == .area && points.count >= 2 {
            edges.append(ProjectionEdge(start: targetIndex, end: 0, preview: true))
        }
    }

    if width <= 0 || height <= 0 || !area.isValid {
        return MeasurementProjection(
            points: Array(repeating: nil, count: points.count),
            segments: [],
            isOutsideView: !edges.isEmpty,
            isEdgeOn: false
        )
    }

    let projected: [ViewportPoint?] = effectivePoints.map { clip in
        guard let clip, let vp = projectToViewport(clip, width: width, height: height), area.contains(vp) else {
            return nil
        }
        return vp
    }

    let segments: [MeasurementSegment] = edges.compactMap { edge in
        guard let a = effectivePoints[edge.start], let b = effectivePoints[edge.end] else { return nil }
        guard let frustum = clipSegmentToViewport(a, b, width: width, height: height) else { return nil }
        guard let visible = clipToViewingArea(frustum, area: area) else { return nil }
        return MeasurementSegment(
            start: visible.start,
            end: visible.end,
            isPreview: edge.preview,
            startIndex: edge.start,
            endIndex: edge.end
        )
    }

    let fill: [ViewportPoint]
    if mode == .area && effectivePoints.count >= 3 && effectivePoints.allSatisfy({ $0 != nil }) {
        let nonNil = effectivePoints.compactMap { $0 }
        let frustumPoly = clipPolygonToViewport(nonNil, width: width, height: height)
        fill = clipPolygonToViewingArea(frustumPoly, area: area)
    } else {
        fill = []
    }

    let edgeOn = mode == .distance && edges.contains { edge in
        guard let a = projected[edge.start], let b = projected[edge.end],
              minimumLengthPixels.isFinite, minimumLengthPixels >= 0.0 else {
            return false
        }
        return hypot(b.x - a.x, b.y - a.y) <= minimumLengthPixels
    }

    return MeasurementProjection(
        points: Array(projected.prefix(points.count)),
        segments: segments,
        isOutsideView: !edges.isEmpty && segments.isEmpty && fill.isEmpty,
        isEdgeOn: edgeOn,
        fillPolygon: fill
    )
}

private func clipToViewingArea(_ segment: ViewportSegment, area: ViewportRect) -> ViewportSegment? {
    let w = area.right - area.left
    let h = area.bottom - area.top
    func normalized(_ p: ViewportPoint) -> ClipPoint {
        ClipPoint(
            x: 2.0 * ((p.x - area.left) / w) - 1.0,
            y: 1.0 - 2.0 * ((p.y - area.top) / h),
            z: 0.0,
            w: 1.0
        )
    }
    guard let clipped = clipSegmentToViewport(normalized(segment.start), normalized(segment.end), width: 1, height: 1) else {
        return nil
    }
    func original(_ p: ViewportPoint) -> ViewportPoint {
        ViewportPoint(x: area.left + p.x * w, y: area.top + p.y * h)
    }
    return ViewportSegment(start: original(clipped.start), end: original(clipped.end))
}

private func clipPolygonToViewingArea(_ points: [ViewportPoint], area: ViewportRect) -> [ViewportPoint] {
    let w = area.right - area.left
    let h = area.bottom - area.top
    let normalized = points.map { p in
        ClipPoint(
            x: 2.0 * ((p.x - area.left) / w) - 1.0,
            y: 1.0 - 2.0 * ((p.y - area.top) / h),
            z: 0.0,
            w: 1.0
        )
    }
    return clipPolygonToViewport(normalized, width: 1, height: 1).map { p in
        ViewportPoint(x: area.left + p.x * w, y: area.top + p.y * h)
    }
}
