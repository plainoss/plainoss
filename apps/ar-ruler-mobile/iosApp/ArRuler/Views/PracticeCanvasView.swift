import SwiftUI
import ArRulerCore

/// Interactive XZ-plane practice canvas with optional 0.5 m grid snapping and sample presets.
public struct PracticeCanvasView: View {
    public let snapshot: MeasurementSnapshot
    public let unit: DistanceUnit
    public let snap: Bool
    public let target: Point3D
    public let fittingPoints: [Point3D]
    public let selectedPoint: Int?
    public let topSafeInset: CGFloat
    public let bottomSafeInset: CGFloat
    public let onCloseArea: () -> Void
    public let onSelect: (Int) -> Void
    public let onTap: (Point3D) -> Void

    public init(
        snapshot: MeasurementSnapshot,
        unit: DistanceUnit,
        snap: Bool,
        target: Point3D,
        fittingPoints: [Point3D],
        selectedPoint: Int?,
        topSafeInset: CGFloat = 0,
        bottomSafeInset: CGFloat = 0,
        onCloseArea: @escaping () -> Void,
        onSelect: @escaping (Int) -> Void,
        onTap: @escaping (Point3D) -> Void
    ) {
        self.snapshot = snapshot
        self.unit = unit
        self.snap = snap
        self.target = target
        self.fittingPoints = fittingPoints
        self.selectedPoint = selectedPoint
        self.topSafeInset = topSafeInset
        self.bottomSafeInset = bottomSafeInset
        self.onCloseArea = onCloseArea
        self.onSelect = onSelect
        self.onTap = onTap
    }

    public var body: some View {
        GeometryReader { geo in
            let w = geo.size.width
            let h = geo.size.height
            let bounds: (minX: Double, maxX: Double, minY: Double, maxY: Double) = {
                guard let first = fittingPoints.first else {
                    return (-2.0, 2.0, -1.5, 1.5)
                }
                var minX = first.x
                var maxX = first.x
                var minY = first.z - first.y * 0.55
                var maxY = minY
                for p in fittingPoints.dropFirst() {
                    let py = p.z - p.y * 0.55
                    if p.x < minX { minX = p.x }
                    if p.x > maxX { maxX = p.x }
                    if py < minY { minY = py }
                    if py > maxY { maxY = py }
                }
                return (minX, maxX, minY, maxY)
            }()
            let minX = bounds.minX
            let maxX = bounds.maxX
            let minY = bounds.minY
            let maxY = bounds.maxY
            let gridLabelY = max(h * 0.17, topSafeInset + 10)
            let contentTop = gridLabelY + 42
            let fallbackBottom = h * 0.72
            let contentBottom = max(contentTop + 80, (bottomSafeInset > contentTop + 20 ? bottomSafeInset : fallbackBottom) - 24)
            let availableH = max(80, contentBottom - contentTop)
            let scale = min(
                w * 0.74 / max(2.0, maxX - minX),
                (availableH * 0.72) / max(2.0, maxY - minY)
            )
            let origin = CGPoint(
                x: w * 0.5 - (minX + maxX) * 0.5 * scale,
                y: contentTop + availableH * 0.5 - (minY + maxY) * 0.5 * scale
            )

            let project: (Point3D) -> CGPoint = { p in
                CGPoint(x: origin.x + p.x * scale, y: origin.y + (p.z - p.y * 0.55) * scale)
            }

            Canvas { context, canvasSize in
                context.fill(Path(CGRect(origin: .zero, size: canvasSize)), with: .color(RulerTheme.ink))

                // Grid lines at 0.5 m intervals
                let step = 0.5
                let gxMin = Int(floor((0 - origin.x) / (scale * step))) - 1
                let gxMax = Int(ceil((canvasSize.width - origin.x) / (scale * step))) + 1
                let gyMin = Int(floor((0 - origin.y) / (scale * step))) - 1
                let gyMax = Int(ceil((canvasSize.height - origin.y) / (scale * step))) + 1

                var gridPath = Path()
                for gx in gxMin...gxMax {
                    let x = origin.x + Double(gx) * step * scale
                    gridPath.move(to: CGPoint(x: x, y: 0))
                    gridPath.addLine(to: CGPoint(x: x, y: canvasSize.height))
                }
                for gy in gyMin...gyMax {
                    let y = origin.y + Double(gy) * step * scale
                    gridPath.move(to: CGPoint(x: 0, y: y))
                    gridPath.addLine(to: CGPoint(x: canvasSize.width, y: y))
                }
                context.stroke(gridPath, with: .color(RulerTheme.outline.opacity(0.28)), lineWidth: 0.75)

                // Area fill
                if snapshot.mode == .area && snapshot.points.count >= 3 {
                    var poly = Path()
                    poly.move(to: project(snapshot.points[0]))
                    for p in snapshot.points.dropFirst() { poly.addLine(to: project(p)) }
                    poly.closeSubpath()
                    context.fill(poly, with: .color(RulerTheme.lime.opacity(snapshot.areaClosed ? 0.26 : 0.16)))
                }

                // Edges
                let stepIdx = (snapshot.mode == .distance) ? 2 : 1
                var idx = 0
                while idx < snapshot.points.count - 1 {
                    var line = Path()
                    line.move(to: project(snapshot.points[idx]))
                    line.addLine(to: project(snapshot.points[idx + 1]))
                    context.stroke(line, with: .color(RulerTheme.lime), style: StrokeStyle(lineWidth: 3, lineCap: .round))
                    idx += stepIdx
                }
                if snapshot.mode == .area && snapshot.points.count >= 3 {
                    var closing = Path()
                    closing.move(to: project(snapshot.points[snapshot.points.count - 1]))
                    closing.addLine(to: project(snapshot.points[0]))
                    let style = snapshot.areaClosed
                        ? StrokeStyle(lineWidth: 3, lineCap: .round)
                        : StrokeStyle(lineWidth: 2, lineCap: .round, dash: [8, 5])
                    context.stroke(closing, with: .color(RulerTheme.lime.opacity(snapshot.areaClosed ? 1 : 0.75)), style: style)
                }

                // Segment labels
                for seg in snapshot.segments {
                    let a = project(snapshot.points[seg.startIndex])
                    let b = project(snapshot.points[seg.endIndex])
                    let mid = CGPoint(x: (a.x + b.x) / 2, y: (a.y + b.y) / 2)
                    let text = L10n.format(
                        "measure_segment_label",
                        default: "%@–%@: %@",
                        "\(seg.startIndex + 1)",
                        "\(seg.endIndex + 1)",
                        formatDistance(seg.length, unit: unit)
                    )
                    context.draw(
                        Text(text).font(.system(size: 13, weight: .semibold)).foregroundStyle(.white),
                        at: CGPoint(x: mid.x, y: mid.y - 12),
                        anchor: .center
                    )
                }

                // Points
                let centerPt = snapshot.points.isEmpty
                    ? CGPoint(x: canvasSize.width / 2, y: canvasSize.height / 2)
                    : project(centroid3D(snapshot.points))
                for (i, pt) in snapshot.points.enumerated() {
                    let p = project(pt)
                    context.fill(Path(ellipseIn: CGRect(x: p.x - 9, y: p.y - 9, width: 18, height: 18)), with: .color(RulerTheme.ink))
                    context.fill(Path(ellipseIn: CGRect(x: p.x - 6, y: p.y - 6, width: 12, height: 12)), with: .color(RulerTheme.lime))
                    if i == 0 && snapshot.canCloseArea && selectedPoint == nil {
                        context.stroke(Path(ellipseIn: CGRect(x: p.x - 18, y: p.y - 18, width: 36, height: 36)), with: .color(RulerTheme.lime), lineWidth: 2)
                    }
                    if selectedPoint == i {
                        context.stroke(Path(ellipseIn: CGRect(x: p.x - 15, y: p.y - 15, width: 30, height: 30)), with: .color(RulerTheme.lime), lineWidth: 2)
                    }
                    let isBelowCenter = p.y > centerPt.y + 4
                    let labelY = isBelowCenter ? p.y + 18 : p.y - 18
                    let anchor: UnitPoint = isBelowCenter ? .top : .bottom
                    context.draw(
                        Text("\(i + 1)").font(.system(size: 12, weight: .bold)).foregroundStyle(.white),
                        at: CGPoint(x: p.x, y: labelY),
                        anchor: anchor
                    )
                }

                // Target reticle
                let t = project(target)
                context.stroke(
                    Path(ellipseIn: CGRect(x: t.x - 13, y: t.y - 13, width: 26, height: 26)),
                    with: .color(RulerTheme.lime.opacity(0.7)),
                    lineWidth: 1
                )

                // Grid label
                let gridText = L10n.format(
                    snap ? "dev_grid_snap_on" : "dev_grid_snap_off",
                    default: snap ? "Grid: %@ · snap on" : "Grid: %@ · snap off",
                    formatDistance(0.5, unit: unit)
                )
                context.draw(
                    Text(gridText).font(.system(size: 11, weight: .medium)).foregroundStyle(RulerTheme.muted),
                    at: CGPoint(x: canvasSize.width / 2, y: gridLabelY),
                    anchor: .top
                )
            }
            .contentShape(Rectangle())
            .onTapGesture { tap in
                // Check hit on existing point first
                if let hit = snapshot.points.indices.last(where: { i in
                    let p = project(snapshot.points[i])
                    return hypot(p.x - tap.x, p.y - tap.y) < 28
                }) {
                    if hit == 0 && snapshot.canCloseArea && selectedPoint == nil {
                        onCloseArea()
                    } else {
                        onSelect(hit)
                    }
                    return
                }
                let worldX = (tap.x - origin.x) / scale
                let worldZ = (tap.y - origin.y) / scale
                onTap(Point3D(x: worldX, y: 0, z: worldZ))
            }
        }
        .accessibilityLabel(L10n.string("dev_practice_canvas_description", default: "Practice measurement canvas"))
    }
}
