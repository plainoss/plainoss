import ArRulerShared
import SwiftUI

struct RulerMarkView: View {
    var color: Color = RulerColors.lime

    var body: some View {
        Canvas { context, size in
            let w = size.width
            let h = size.height
            let rect = CGRect(x: w * 0.1, y: h * 0.25, width: w * 0.8, height: h * 0.5)
            let rounded = Path(roundedRect: rect, cornerRadius: 3)
            context.stroke(rounded, with: .color(color), lineWidth: 2)
            for i in 1...4 {
                let x = w * (0.1 + CGFloat(i) * 0.16)
                let tickH = (i % 2 == 0) ? 0.5 : 0.42
                var tick = Path()
                tick.move(to: CGPoint(x: x, y: h * 0.25))
                tick.addLine(to: CGPoint(x: x, y: h * tickH))
                context.stroke(tick, with: .color(color), lineWidth: 2)
            }
        }
    }
}

struct ReticleView: View {
    let ready: Bool

    var body: some View {
        Canvas { context, size in
            let color = ready ? RulerColors.lime : Color.white.opacity(0.7)
            let center = CGPoint(x: size.width / 2, y: size.height / 2)
            context.fill(
                Path(ellipseIn: CGRect(origin: .zero, size: size)),
                with: .color(RulerColors.ink.opacity(0.5))
            )
            let ringR = size.width * 0.35
            context.stroke(
                Path(ellipseIn: CGRect(x: center.x - ringR, y: center.y - ringR, width: ringR * 2, height: ringR * 2)),
                with: .color(color),
                lineWidth: 2
            )
            let dotR: CGFloat = 3
            context.fill(
                Path(ellipseIn: CGRect(x: center.x - dotR, y: center.y - dotR, width: dotR * 2, height: dotR * 2)),
                with: .color(color)
            )
        }
        .frame(width: 42, height: 42)
        .accessibilityHidden(true)
    }
}

struct MeasurementOverlayView: View {
    let frame: ArFrame
    let mode: MeasurementMode
    let projection: MeasurementProjection
    let cameraProjection: MeasurementProjection
    let viewingArea: ViewportRect
    let segmentTexts: [Int: String]
    let areaClosed: Bool
    let canCloseArea: Bool
    let onSelect: (Int) -> Void
    let onPlace: (Float, Float) -> Void

    @Environment(\.displayScale) private var displayScale

    var body: some View {
        GeometryReader { geo in
            Canvas { context, size in
                guard frame.width > 0, frame.height > 0, frame.mode == mode else { return }
                let scaleX = size.width / CGFloat(frame.width)
                let scaleY = size.height / CGFloat(frame.height)
                func pos(_ pt: ViewportPoint) -> CGPoint {
                    CGPoint(x: CGFloat(pt.x) * scaleX, y: CGFloat(pt.y) * scaleY)
                }
                let top = CGFloat(viewingArea.top) * scaleY
                let bottom = CGFloat(viewingArea.bottom) * scaleY
                let accent = (frame.tracking && frame.anchorsTracking) ? RulerColors.lime : RulerColors.muted

                context.clip(to: Path(CGRect(origin: .zero, size: size)))

                if mode == .area && projection.fillPolygon.count >= 3 {
                    var poly = Path()
                    let first = pos(projection.fillPolygon[0])
                    poly.move(to: first)
                    for pt in projection.fillPolygon.dropFirst() {
                        poly.addLine(to: pos(pt))
                    }
                    poly.closeSubpath()
                    context.fill(poly, with: .color(accent.opacity(areaClosed ? 0.26 : 0.18)))
                }

                for segment in projection.segments {
                    var line = Path()
                    line.move(to: pos(segment.start))
                    line.addLine(to: pos(segment.end))
                    let strokeColor = segment.isPreview ? accent.opacity(0.8) : accent
                    let style = StrokeStyle(
                        lineWidth: segment.isPreview ? 2 : 3,
                        lineCap: .round,
                        dash: segment.isPreview ? [8, 5] : []
                    )
                    context.stroke(line, with: .color(strokeColor), style: style)
                }

                for (index, maybePoint) in projection.points.enumerated() {
                    guard let point = maybePoint as? ViewportPoint else { continue }
                    let p = pos(point)
                    context.fill(
                        Path(ellipseIn: CGRect(x: p.x - 8, y: p.y - 8, width: 16, height: 16)),
                        with: .color(RulerColors.ink)
                    )
                    context.fill(
                        Path(ellipseIn: CGRect(x: p.x - 5, y: p.y - 5, width: 10, height: 10)),
                        with: .color(accent)
                    )
                    if index == 0 && canCloseArea {
                        context.stroke(
                            Path(ellipseIn: CGRect(x: p.x - 18, y: p.y - 18, width: 36, height: 36)),
                            with: .color(accent),
                            lineWidth: 2
                        )
                    }
                    if frame.selectedPointIndex?.intValue == index {
                        context.stroke(
                            Path(ellipseIn: CGRect(x: p.x - 14, y: p.y - 14, width: 28, height: 28)),
                            with: .color(accent),
                            lineWidth: 2
                        )
                    }
                    drawLabel(
                        "\(index + 1)",
                        in: &context,
                        centerX: p.x,
                        y: p.y - 22,
                        fontSize: 12,
                        weight: .medium,
                        maxWidth: size.width
                    )
                }

                if viewingArea.isValid && bottom - top >= 30 {
                    for segment in cameraProjection.segments {
                        guard let text = segmentTexts[Int(segment.startIndex)] else { continue }
                        let a = pos(segment.start)
                        let b = pos(segment.end)
                        let mid = CGPoint(x: (a.x + b.x) / 2, y: (a.y + b.y) / 2)
                        let clampedY = min(bottom - 14, max(top + 14, mid.y - 24))
                        drawLabel(
                            text,
                            in: &context,
                            centerX: mid.x,
                            y: clampedY,
                            fontSize: 16,
                            weight: .medium,
                            maxWidth: size.width
                        )
                    }
                }
            }
            .contentShape(Rectangle())
            .gesture(
                SpatialTapGesture().onEnded { value in
                    guard frame.width > 0, frame.height > 0, frame.mode == mode, geo.size.width > 0, geo.size.height > 0 else { return }
                    let x = Float(value.location.x * CGFloat(frame.width) / geo.size.width)
                    let y = Float(value.location.y * CGFloat(frame.height) / geo.size.height)
                    guard viewingArea.contains(point: ViewportPoint(x: Double(x), y: Double(y))) else { return }
                    let hitThreshold = Float(28.0 * displayScale)
                    var hitIndex: Int?
                    for index in projection.points.indices.reversed() {
                        guard let pt = projection.points[index] as? ViewportPoint else { continue }
                        let dist = hypot(Float(pt.x) - x, Float(pt.y) - y)
                        if dist < hitThreshold {
                            hitIndex = index
                            break
                        }
                    }
                    if let hitIndex {
                        onSelect(hitIndex)
                    } else {
                        onPlace(x, y)
                    }
                }
            )
        }
    }

    private func drawLabel(
        _ string: String,
        in context: inout GraphicsContext,
        centerX: CGFloat,
        y: CGFloat,
        fontSize: CGFloat,
        weight: Font.Weight,
        maxWidth: CGFloat
    ) {
        let resolved = context.resolve(
            Text(string)
                .font(.system(size: fontSize, weight: weight))
                .foregroundStyle(.white)
        )
        let measured = resolved.measure(in: CGSize(width: maxWidth, height: 60))
        let halfW = min(measured.width, maxWidth) / 2
        let clampedX = min(maxWidth - halfW, max(halfW, centerX))
        var shadowContext = context
        shadowContext.addFilter(.shadow(color: .black.opacity(0.9), radius: 3, x: 0, y: 1))
        shadowContext.draw(resolved, at: CGPoint(x: clampedX, y: y), anchor: .center)
    }
}
