import SunTrackerCore
import SwiftUI

private struct MapOverlayPalette {
    let ink: Color
    let halo: Color
    let shadow: Color
    let pin: Color
    let sunrise: Color = PhaseColors.sunrise
    let sunset: Color = PhaseColors.sunset
    let sun: Color = PhaseColors.sun

    static func forStyle(_ style: MapStyle) -> MapOverlayPalette {
        switch style {
        case .streets:
            return MapOverlayPalette(
                ink: Color(hex: 0x151A2B),
                halo: .white,
                shadow: Color(hex: 0x3B4BA8),
                pin: Color(hex: 0xB45F00)
            )
        case .dark:
            return MapOverlayPalette(
                ink: Color(hex: 0xEEF0F8),
                halo: Color(hex: 0x0B0F1E),
                shadow: Color(hex: 0xB6BEFF),
                pin: Color(hex: 0xFFB547)
            )
        case .satellite:
            return MapOverlayPalette(
                ink: .white,
                halo: Color.black.opacity(0.9),
                shadow: Color(hex: 0xD6DCFF),
                pin: Color(hex: 0xFFB547)
            )
        }
    }
}

/// Real-time sun geometry drawn above Apple Maps: compass ring, phase-colored day path,
/// sunrise/sunset/sun/shadow rays, true-scale pole shadow + hourly sweep + tip trace, pin & grip handle.
struct SunOverlayView: View {
    let controller: MapKitController
    let sun: SunState
    let day: DayOverlay
    let mapStyle: MapStyle
    let followCamera: Bool
    let pending: GeoPoint?
    let dragPoint: GeoPoint?
    let showHandle: Bool
    let visibleRect: CGRect

    static let pinHandleOffset: CGFloat = 56
    static let pinGrabRadius: CGFloat = 32

    var body: some View {
        let palette = MapOverlayPalette.forStyle(mapStyle)
        let labels = SunStrings.formatLabels
        let cardinals: [(String, Double)] = [
            (SunFormat.compass(0.0, labels: labels), 0.0),
            (SunFormat.compass(90.0, labels: labels), 90.0),
            (SunFormat.compass(180.0, labels: labels), 180.0),
            (SunFormat.compass(270.0, labels: labels), 270.0),
        ]
        // Touch cameraVersion to subscribe Canvas to live pan/zoom/rotate updates
        let _ = controller.cameraVersion
        let summary = SunStrings.overlaySummary(state: sun, day: day)

        Canvas { context, size in
            guard size.width > 1, size.height > 1 else { return }
            let pinPoint: GeoPoint
            if let dragPoint {
                pinPoint = dragPoint
            } else if followCamera {
                guard let target = controller.cameraTarget() else { return }
                pinPoint = target
            } else {
                pinPoint = sun.place.point
            }

            guard let centerCG = controller.toScreen(pinPoint) else { return }
            let center = Point2D(x: Double(centerCG.x), y: Double(centerCG.y))
            let bearing = controller.bearing
            let vis = Rect2D(
                left: Double(visibleRect.minX),
                top: Double(visibleRect.minY),
                right: Double(visibleRect.maxX),
                bottom: Double(visibleRect.maxY)
            )
            let ring = MapGeometry.ringRadius(center: center, visible: vis, minPt: 72, maxPt: 150)

            drawCompassRing(in: &context, center: center, ring: ring, bearing: bearing, cardinals: cardinals, palette: palette)
            drawDayPath(in: &context, center: center, ring: ring, bearing: bearing, day: day)
            drawRays(in: &context, center: center, ring: ring, bearing: bearing, sun: sun, day: day, palette: palette)
            drawPoleShadow(in: &context, size: size, pinPoint: pinPoint, center: center, sun: sun, day: day, palette: palette)
            if showHandle {
                drawPinHandle(in: &context, center: center, palette: palette)
            }
            drawPin(in: &context, center: center, palette: palette)
            if let pending, let pendingCG = controller.toScreen(pending) {
                drawPendingPin(in: &context, at: pendingCG, palette: palette)
            }
        }
        .allowsHitTesting(false)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(summary)
    }

    private func pt(_ p: Point2D) -> CGPoint { CGPoint(x: p.x, y: p.y) }

    private func drawHaloText(
        in context: inout GraphicsContext,
        text: String,
        at point: Point2D,
        color: Color,
        halo: Color,
        font: Font
    ) {
        let center = pt(point)
        let haloResolved = context.resolve(Text(text).font(font).foregroundStyle(halo.opacity(0.85)))
        let resolved = context.resolve(Text(text).font(font).foregroundStyle(color))
        context.draw(haloResolved, at: CGPoint(x: center.x - 1, y: center.y - 1), anchor: .center)
        context.draw(haloResolved, at: CGPoint(x: center.x + 1, y: center.y - 1), anchor: .center)
        context.draw(haloResolved, at: CGPoint(x: center.x - 1, y: center.y + 1), anchor: .center)
        context.draw(haloResolved, at: CGPoint(x: center.x + 1, y: center.y + 1), anchor: .center)
        context.draw(resolved, at: center, anchor: .center)
    }

    private func drawCompassRing(
        in context: inout GraphicsContext,
        center: Point2D,
        ring: Double,
        bearing: Double,
        cardinals: [(String, Double)],
        palette: MapOverlayPalette
    ) {
        let circle = Path(ellipseIn: CGRect(x: center.x - ring, y: center.y - ring, width: ring * 2, height: ring * 2))
        context.stroke(circle, with: .color(palette.halo.opacity(0.35)), lineWidth: 3)
        context.stroke(circle, with: .color(palette.ink.opacity(0.35)), lineWidth: 1)

        for deg in stride(from: 0, to: 360, by: 15) {
            let major = deg % 90 == 0
            let length = major ? 9.0 : 4.0
            var tick = Path()
            tick.move(to: pt(MapGeometry.polar(center: center, radius: ring - length, azimuth: Double(deg), bearing: bearing)))
            tick.addLine(to: pt(MapGeometry.polar(center: center, radius: ring, azimuth: Double(deg), bearing: bearing)))
            context.stroke(
                tick,
                with: .color(palette.ink.opacity(major ? 0.7 : 0.35)),
                style: StrokeStyle(lineWidth: major ? 1.5 : 1.0, lineCap: .round)
            )
        }

        for (name, az) in cardinals {
            let pos = MapGeometry.polar(center: center, radius: ring - 20.0, azimuth: az, bearing: bearing)
            drawHaloText(
                in: &context,
                text: name,
                at: pos,
                color: az == 0.0 ? palette.sunset : palette.ink,
                halo: palette.halo,
                font: .system(size: 12, weight: .semibold)
            )
        }
    }

    private func drawDayPath(
        in context: inout GraphicsContext,
        center: Point2D,
        ring: Double,
        bearing: Double,
        day: DayOverlay
    ) {
        let range = (day.maxAltitude - day.minAltitude) > 0.1 ? (day.maxAltitude - day.minAltitude) : 1.0
        for run in day.path where run.count >= 2 {
            for i in 0..<(run.count - 1) {
                let a = run[i]
                let b = run[i + 1]
                let f = clampDouble(((a.altitude + b.altitude) / 2.0 - day.minAltitude) / range, 0.0, 1.0)
                let width = 2.0 + 6.0 * f
                let from = pt(MapGeometry.polar(center: center, radius: ring, azimuth: a.azimuth, bearing: bearing))
                let to = pt(MapGeometry.polar(center: center, radius: ring, azimuth: b.azimuth, bearing: bearing))
                var seg = Path()
                seg.move(to: from)
                seg.addLine(to: to)
                context.stroke(seg, with: .color(.black.opacity(0.18)), style: StrokeStyle(lineWidth: width + 2, lineCap: .round))
                context.stroke(seg, with: .color(PhaseColors.of(a.phase).opacity(0.45 + 0.55 * f)), style: StrokeStyle(lineWidth: width, lineCap: .round))
            }
        }
    }

    private func drawRays(
        in context: inout GraphicsContext,
        center: Point2D,
        ring: Double,
        bearing: Double,
        sun: SunState,
        day: DayOverlay,
        palette: MapOverlayPalette
    ) {
        let events: [(TimedBearing, Color, String)] = [
            day.sunrise.map { ($0, palette.sunrise, "↑") },
            day.sunset.map { ($0, palette.sunset, "↓") },
        ].compactMap { $0 }

        for (ev, color, arrow) in events {
            var line = Path()
            line.move(to: pt(center))
            line.addLine(to: pt(MapGeometry.polar(center: center, radius: ring, azimuth: ev.azimuth, bearing: bearing)))
            context.stroke(line, with: .color(color), style: StrokeStyle(lineWidth: 2, lineCap: .round, dash: [6, 5]))
            let lblPos = MapGeometry.polar(center: center, radius: ring + 22, azimuth: ev.azimuth, bearing: bearing)
            drawHaloText(
                in: &context,
                text: "\(arrow) \(ev.time)",
                at: lblPos,
                color: color,
                halo: palette.halo,
                font: .system(size: 12, weight: .medium).monospacedDigit()
            )
        }

        let pos = sun.sun
        let sunDot = MapGeometry.polar(center: center, radius: ring, azimuth: pos.azimuth, bearing: bearing)
        if pos.isUp {
            var sunLine = Path()
            sunLine.move(to: pt(center))
            sunLine.addLine(to: pt(sunDot))
            context.stroke(sunLine, with: .color(palette.sun), style: StrokeStyle(lineWidth: 2.5, lineCap: .round))

            if let sh = sun.shadow {
                var shLine = Path()
                shLine.move(to: pt(center))
                shLine.addLine(to: pt(MapGeometry.polar(center: center, radius: ring, azimuth: sh.azimuth, bearing: bearing)))
                context.stroke(shLine, with: .color(palette.shadow.opacity(0.6)), style: StrokeStyle(lineWidth: 1.5, lineCap: .round, dash: [6, 5]))
            }
            let haloDot = Path(ellipseIn: CGRect(x: sunDot.x - 10, y: sunDot.y - 10, width: 20, height: 20))
            context.fill(haloDot, with: .color(palette.halo))
            let coreDot = Path(ellipseIn: CGRect(x: sunDot.x - 8, y: sunDot.y - 8, width: 16, height: 16))
            context.fill(coreDot, with: .color(palette.sun))
        } else {
            let outline = Path(ellipseIn: CGRect(x: sunDot.x - 6, y: sunDot.y - 6, width: 12, height: 12))
            context.stroke(outline, with: .color(palette.sun.opacity(0.7)), lineWidth: 2)
        }
    }

    private func drawPoleShadow(
        in context: inout GraphicsContext,
        size: CGSize,
        pinPoint: GeoPoint,
        center: Point2D,
        sun: SunState,
        day: DayOverlay,
        palette: MapOverlayPalette
    ) {
        let bounds = Rect2D(left: 0, top: 0, right: Double(size.width), bottom: Double(size.height))
        let tips: [Point2D] = day.sweep.compactMap { s in
            guard let cg = controller.toScreen(pinPoint.destination(bearing: s.azimuth, meters: s.length)) else { return nil }
            return Point2D(x: Double(cg.x), y: Double(cg.y))
        }

        if tips.count == day.sweep.count && !tips.isEmpty {
            for tip in tips {
                if let (a, b) = MapGeometry.clip(center, tip, rect: bounds) {
                    var ray = Path()
                    ray.move(to: pt(a))
                    ray.addLine(to: pt(b))
                    context.stroke(ray, with: .color(palette.shadow.opacity(0.18)), lineWidth: 1.5)
                }
            }
            var trace = Path()
            trace.move(to: pt(tips[0]))
            for tip in tips.dropFirst() { trace.addLine(to: pt(tip)) }
            context.stroke(trace, with: .color(palette.shadow.opacity(0.65)), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))

            for idx in MapGeometry.spacedIndices(points: tips, minDistance: 22) {
                let tip = tips[idx]
                if bounds.contains(tip) {
                    context.fill(Path(ellipseIn: CGRect(x: tip.x - 2.5, y: tip.y - 2.5, width: 5, height: 5)), with: .color(palette.shadow))
                    let away = max(hypot(tip.x - center.x, tip.y - center.y), 1.0)
                    let out = Point2D(x: (tip.x - center.x) / away * 12.0, y: (tip.y - center.y) / away * 12.0)
                    drawHaloText(
                        in: &context,
                        text: day.sweep[idx].hourLabel,
                        at: tip + out,
                        color: palette.shadow,
                        halo: palette.halo,
                        font: .system(size: 10).monospacedDigit()
                    )
                }
            }
        }

        guard let shadow = sun.shadow,
              let tipCG = controller.toScreen(pinPoint.destination(bearing: shadow.azimuth, meters: shadow.length)) else { return }
        let tip = Point2D(x: Double(tipCG.x), y: Double(tipCG.y))
        guard let (start, end) = MapGeometry.clip(center, tip, rect: bounds.deflated(by: 16)) else { return }

        var shPath = Path()
        shPath.move(to: pt(start))
        shPath.addLine(to: pt(end))
        context.stroke(shPath, with: .color(palette.halo.opacity(0.7)), style: StrokeStyle(lineWidth: 8, lineCap: .round))
        context.stroke(shPath, with: .color(palette.shadow), style: StrokeStyle(lineWidth: 5, lineCap: .round))

        if end != tip {
            let angle = atan2(tip.y - center.y, tip.x - center.x)
            let len = 12.0
            let spread = 0.5
            var head = Path()
            head.move(to: pt(end))
            head.addLine(to: CGPoint(x: end.x - len * cos(angle - spread), y: end.y - len * sin(angle - spread)))
            head.addLine(to: CGPoint(x: end.x - len * cos(angle + spread), y: end.y - len * sin(angle + spread)))
            head.closeSubpath()
            context.fill(head, with: .color(palette.shadow))

            let vec = center - end
            let dist = max(vec.distance, 1.0)
            let inward = Point2D(x: vec.x / dist * 28.0, y: vec.y / dist * 28.0)
            drawHaloText(
                in: &context,
                text: SunFormat.length(shadow.length, unit: sun.unit),
                at: end + inward,
                color: palette.shadow,
                halo: palette.halo,
                font: .system(size: 12, weight: .semibold).monospacedDigit()
            )
        } else {
            context.fill(Path(ellipseIn: CGRect(x: tip.x - 4, y: tip.y - 4, width: 8, height: 8)), with: .color(palette.shadow))
        }
    }

    private func drawPin(in context: inout GraphicsContext, center: Point2D, palette: MapOverlayPalette) {
        context.fill(Path(ellipseIn: CGRect(x: center.x - 10, y: center.y - 9, width: 20, height: 20)), with: .color(.black.opacity(0.25)))
        context.fill(Path(ellipseIn: CGRect(x: center.x - 9, y: center.y - 9, width: 18, height: 18)), with: .color(.white))
        context.fill(Path(ellipseIn: CGRect(x: center.x - 6, y: center.y - 6, width: 12, height: 12)), with: .color(palette.pin))
    }

    private func drawPinHandle(in context: inout GraphicsContext, center: Point2D, palette: MapOverlayPalette) {
        let grip = Point2D(x: center.x, y: center.y + Double(Self.pinHandleOffset))
        let r = 14.0
        var stem = Path()
        stem.move(to: pt(center))
        stem.addLine(to: pt(grip))
        context.stroke(stem, with: .color(palette.halo), style: StrokeStyle(lineWidth: 4, lineCap: .round))
        context.stroke(stem, with: .color(palette.pin), style: StrokeStyle(lineWidth: 2, lineCap: .round))

        context.fill(Path(ellipseIn: CGRect(x: grip.x - (r + 1), y: grip.y - r, width: (r + 1) * 2, height: (r + 1) * 2)), with: .color(.black.opacity(0.25)))
        let disc = Path(ellipseIn: CGRect(x: grip.x - r, y: grip.y - r, width: r * 2, height: r * 2))
        context.fill(disc, with: .color(.white))
        context.stroke(disc, with: .color(palette.pin), lineWidth: 2)

        let a = 6.0
        let h = 2.5
        let dirs = [Point2D(x: 0, y: -1), Point2D(x: 0, y: 1), Point2D(x: -1, y: 0), Point2D(x: 1, y: 0)]
        for d in dirs {
            let tip = grip + d * a
            let base = grip + d * (a - h)
            let side = Point2D(x: -d.y, y: d.x) * h
            var tri = Path()
            tri.move(to: pt(tip))
            tri.addLine(to: pt(base + side))
            tri.addLine(to: pt(base - side))
            tri.closeSubpath()
            context.fill(tri, with: .color(palette.pin))
        }
    }

    private func drawPendingPin(in context: inout GraphicsContext, at point: CGPoint, palette: MapOverlayPalette) {
        let outer = Path(ellipseIn: CGRect(x: point.x - 14, y: point.y - 14, width: 28, height: 28))
        context.fill(outer, with: .color(palette.halo.opacity(0.6)))
        context.stroke(outer, with: .color(palette.pin), style: StrokeStyle(lineWidth: 2, dash: [5, 4]))
        context.fill(Path(ellipseIn: CGRect(x: point.x - 3, y: point.y - 3, width: 6, height: 6)), with: .color(palette.pin))
    }
}
