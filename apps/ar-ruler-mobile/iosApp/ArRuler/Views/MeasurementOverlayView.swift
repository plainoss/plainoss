import SwiftUI
import ArRulerCore

/// Full-screen SwiftUI overlay drawing projected fill polygons, solid/dashed segments, numbered
/// anchor markers, close-area ring, selection ring, and unobscured segment labels.
public struct MeasurementOverlayView: View {
    public let frame: ArFrameSnapshot
    public let mode: MeasurementMode
    public let overlayProjection: MeasurementProjection
    public let cameraProjection: MeasurementProjection
    public let viewingArea: ViewportRect
    public let segmentTexts: [Int: String]
    public let areaClosed: Bool
    public let canCloseArea: Bool
    public let useSceneKitGeometry: Bool
    public let onSelect: (Int) -> Void
    public let onPlace: (Float, Float) -> Void

    public init(
        frame: ArFrameSnapshot,
        mode: MeasurementMode,
        overlayProjection: MeasurementProjection,
        cameraProjection: MeasurementProjection,
        viewingArea: ViewportRect,
        segmentTexts: [Int: String],
        areaClosed: Bool,
        canCloseArea: Bool,
        useSceneKitGeometry: Bool = false,
        onSelect: @escaping (Int) -> Void,
        onPlace: @escaping (Float, Float) -> Void
    ) {
        self.frame = frame
        self.mode = mode
        self.overlayProjection = overlayProjection
        self.cameraProjection = cameraProjection
        self.viewingArea = viewingArea
        self.segmentTexts = segmentTexts
        self.areaClosed = areaClosed
        self.canCloseArea = canCloseArea
        self.useSceneKitGeometry = useSceneKitGeometry
        self.onSelect = onSelect
        self.onPlace = onPlace
    }

    public var body: some View {
        GeometryReader { geo in
            let size = geo.size
            Canvas { context, canvasSize in
                guard frame.width > 0, frame.height > 0, frame.mode == mode else { return }
                let scaleX = canvasSize.width / CGFloat(frame.width)
                let scaleY = canvasSize.height / CGFloat(frame.height)
                func pos(_ p: ViewportPoint) -> CGPoint {
                    CGPoint(x: CGFloat(p.x) * scaleX, y: CGFloat(p.y) * scaleY)
                }

                let color = (frame.tracking && frame.anchorsTracking) ? RulerTheme.lime : RulerTheme.muted

                if !useSceneKitGeometry {
                    // Filled polygon for area mode
                    if mode == .area && overlayProjection.fillPolygon.count >= 3 {
                        var path = Path()
                        path.move(to: pos(overlayProjection.fillPolygon[0]))
                        for p in overlayProjection.fillPolygon.dropFirst() {
                            path.addLine(to: pos(p))
                        }
                        path.closeSubpath()
                        context.fill(path, with: .color(color.opacity(areaClosed ? 0.26 : 0.18)))
                    }

                    // Segments
                    let solidStroke = StrokeStyle(lineWidth: 3, lineCap: .round)
                    let previewStroke = StrokeStyle(lineWidth: 2, lineCap: .round, dash: [8, 5])
                    for seg in overlayProjection.segments {
                        var line = Path()
                        line.move(to: pos(seg.start))
                        line.addLine(to: pos(seg.end))
                        context.stroke(
                            line,
                            with: .color(seg.isPreview ? color.opacity(0.8) : color),
                            style: seg.isPreview ? previewStroke : solidStroke
                        )
                    }
                }

                // Numbered anchor markers
                if !useSceneKitGeometry {
                    for (index, pt) in overlayProjection.points.enumerated() {
                        guard let pt else { continue }
                        let p = pos(pt)
                        context.fill(Path(ellipseIn: CGRect(x: p.x - 8, y: p.y - 8, width: 16, height: 16)), with: .color(RulerTheme.ink))
                        context.fill(Path(ellipseIn: CGRect(x: p.x - 5, y: p.y - 5, width: 10, height: 10)), with: .color(color))
                        if index == 0 && canCloseArea {
                            context.stroke(Path(ellipseIn: CGRect(x: p.x - 18, y: p.y - 18, width: 36, height: 36)), with: .color(color), lineWidth: 2)
                        }
                        if frame.selectedPointIndex == index {
                            context.stroke(Path(ellipseIn: CGRect(x: p.x - 14, y: p.y - 14, width: 28, height: 28)), with: .color(color), lineWidth: 2)
                        }
                        let numText = Text("\(index + 1)")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(.white)
                        context.draw(context.resolve(numText), at: CGPoint(x: p.x, y: p.y - 18), anchor: .bottom)
                    }

                    // Segment labels clamped to unobscured viewing area
                    let top = CGFloat(viewingArea.top) * scaleY
                    let bottom = CGFloat(viewingArea.bottom) * scaleY
                    if viewingArea.isValid && (bottom - top) >= 30 {
                        for seg in cameraProjection.segments {
                            guard let text = segmentTexts[seg.startIndex] else { continue }
                            let a = pos(seg.start)
                            let b = pos(seg.end)
                            let mid = CGPoint(x: (a.x + b.x) / 2, y: (a.y + b.y) / 2)
                            let resolved = context.resolve(
                                Text(text)
                                    .font(.system(size: 15, weight: .medium))
                                    .foregroundStyle(.white)
                            )
                            let measured = resolved.measure(in: canvasSize)
                            let halfW = min(measured.width, canvasSize.width) / 2
                            let x = min(max(halfW + 4, mid.x), canvasSize.width - halfW - 4)
                            let y = min(max(top + 22, mid.y - 16), bottom - 12)
                            context.draw(resolved, at: CGPoint(x: x, y: y), anchor: .center)
                        }
                    }
                }
            }
            .contentShape(Rectangle())
            .onTapGesture { tap in
                guard frame.width > 0, frame.height > 0, frame.mode == mode, size.width > 0, size.height > 0 else { return }
                let px = Float(tap.x * CGFloat(frame.width) / size.width)
                let py = Float(tap.y * CGFloat(frame.height) / size.height)
                guard viewingArea.contains(ViewportPoint(x: Double(px), y: Double(py))) else { return }
                let hitThreshold = 28.0 * Double(CGFloat(frame.width) / size.width)
                let hit = overlayProjection.points.indices.last { index in
                    guard let pt = overlayProjection.points[index] else { return false }
                    return hypot(pt.x - Double(px), pt.y - Double(py)) < hitThreshold
                }
                if let hit {
                    onSelect(hit)
                } else {
                    onPlace(px, py)
                }
            }
        }
        .accessibilityHidden(true)
    }
}
