import SunTrackerCore
import SwiftUI

struct PaintedSkyColors: Sendable, Equatable {
    let zenith: Color
    let horizon: Color
    let ground: Color
    let glow: Color

    static func from(_ sky: SkyColors) -> PaintedSkyColors {
        let groundArgb = SkyPalette.lerp(from: 0xFF0D1018, to: sky.horizon, fraction: 0.15)
        return PaintedSkyColors(
            zenith: Color(argb: sky.zenith),
            horizon: Color(argb: sky.horizon),
            ground: Color(argb: groundArgb),
            glow: Color(argb: sky.glow)
        )
    }
}

struct ArOverlayModel: Sendable, Equatable {
    let path: SunPath
    let sun: Direction
    let sunLabel: String
    let nowSun: Direction?
    let paintedSky: PaintedSkyColors?
}

/// Live 60/120Hz AR canvas drawing the painted sky (when camera is off), horizon + compass tape,
/// day sun path (solid above, dashed below), hour ticks, sunrise/sunset points, now-sun ring,
/// selected sun disc + Find Sun pulse, and off-screen directional edge arrow.
struct ArOverlayView: View {
    let model: ArOverlayModel
    let pose: CameraPose?
    let cameraFrame: CameraFrame?
    let showsCamera: Bool
    let displayRotationDegrees: Int
    let pulse: Double
    var bottomObstacleHeight: CGFloat = 0

    var body: some View {
        let labels = SunStrings.formatLabels
        let sunriseText = model.path.sunrise.map { SunStrings.formatted("ar_path_sunrise", $0.label) }
        let sunsetText = model.path.sunset.map { SunStrings.formatted("ar_path_sunset", $0.label) }
        let nowText = SunStrings.localized("ar_now")

        Canvas { context, size in
            guard size.width > 1, size.height > 1 else { return }
            let fov: Double
            if showsCamera, let frame = cameraFrame, let optics = frame.optics {
                fov = CameraFov.verticalDegrees(
                    optics: optics,
                    streamAspect: frame.streamAspect,
                    displayRotationDegrees: displayRotationDegrees,
                    viewWidth: Double(size.width),
                    viewHeight: Double(size.height)
                )
            } else {
                fov = CameraFov.fallbackDegrees(viewWidth: Double(size.width), viewHeight: Double(size.height))
            }

            let focalPx = Horizon.focalPx(height: Double(size.height), verticalFovDegrees: fov)
            let horizon = pose.flatMap { Horizon.line(pose: $0, focalPx: focalPx) }

            if let painted = model.paintedSky {
                drawPaintedSky(in: &context, size: size, sky: painted, pose: pose, horizon: horizon)
            }
            guard let pose else { return }

            let projection = SkyProjection(width: Double(size.width), height: Double(size.height), verticalFovDegrees: fov)
            let limit = 4.0 * max(Double(size.width), Double(size.height))

            func project(_ az: Double, _ alt: Double) -> CGPoint? {
                let p = projection.project(pose: pose, azimuth: az, altitude: alt)
                guard p.inFront, abs(p.x) < limit, abs(p.y) < limit else { return nil }
                return CGPoint(x: p.x, y: p.y)
            }

            let sunPt = project(model.sun.azimuth, model.sun.altitude)
            if let painted = model.paintedSky, let sunPt, model.sun.altitude > -6 {
                let radius = 0.45 * min(size.width, size.height)
                context.fill(
                    Path(ellipseIn: CGRect(x: sunPt.x - radius, y: sunPt.y - radius, width: radius * 2, height: radius * 2)),
                    with: .radialGradient(Gradient(colors: [painted.glow.opacity(0.7), .clear]), center: sunPt, startRadius: 0, endRadius: radius)
                )
            }

            let bottomDockTopY = size.height - bottomObstacleHeight
            let compassDockY = Self.compassDockY(canvasHeight: size.height, bottomObstacleHeight: bottomObstacleHeight)
            let shouldDockCompassTape = Self.shouldDockCompassTape(
                horizon: horizon,
                pose: pose,
                canvasSize: size,
                bottomObstacleHeight: bottomObstacleHeight
            )

            if shouldDockCompassTape {
                drawDockedCompassTape(
                    in: &context,
                    size: size,
                    pose: pose,
                    focalPx: focalPx,
                    y: compassDockY,
                    labels: labels
                )
            } else if let horizon {
                context.drawLayer { layer in
                    layer.clip(to: Path(CGRect(x: 0, y: 0, width: size.width, height: max(0, bottomDockTopY - 6))))
                    drawHorizon(in: &layer, size: size, h: horizon, project: project, labels: labels)
                }
            }

            drawSunPath(
                in: &context,
                path: model.path,
                project: project,
                sunriseText: sunriseText,
                sunsetText: sunsetText
            )

            if let now = model.nowSun, let nowPt = project(now.azimuth, now.altitude) {
                let ring = Path(ellipseIn: CGRect(x: nowPt.x - 12, y: nowPt.y - 12, width: 24, height: 24))
                context.stroke(ring, with: .color(.white.opacity(0.75)), lineWidth: 2)
                drawShadowText(in: &context, text: nowText, at: CGPoint(x: nowPt.x, y: nowPt.y - 20), color: .white.opacity(0.8), font: .system(size: 12))
            }

            if let sunPt, sunPt.x >= 0, sunPt.x <= size.width, sunPt.y >= 0, sunPt.y <= size.height {
                drawSun(in: &context, at: sunPt, label: model.sunLabel, pulse: pulse)
            } else {
                let angle = projection.directionAngle(pose: pose, azimuth: model.sun.azimuth, altitude: model.sun.altitude)
                drawEdgeArrow(in: &context, size: size, angle: angle, pulse: pulse)
            }
        }
        .allowsHitTesting(false)
    }

    private func drawShadowText(
        in context: inout GraphicsContext,
        text: String,
        at point: CGPoint,
        color: Color,
        font: Font
    ) {
        let shadow = context.resolve(Text(text).font(font).foregroundStyle(.black.opacity(0.65)))
        let resolved = context.resolve(Text(text).font(font).foregroundStyle(color))
        context.draw(shadow, at: CGPoint(x: point.x - 1, y: point.y - 1), anchor: .center)
        context.draw(shadow, at: CGPoint(x: point.x + 1, y: point.y - 1), anchor: .center)
        context.draw(shadow, at: CGPoint(x: point.x - 1, y: point.y + 1), anchor: .center)
        context.draw(shadow, at: CGPoint(x: point.x + 1, y: point.y + 1), anchor: .center)
        context.draw(resolved, at: point, anchor: .center)
    }

    private func drawPaintedSky(
        in context: inout GraphicsContext,
        size: CGSize,
        sky: PaintedSkyColors,
        pose: CameraPose?,
        horizon: HorizonLine?
    ) {
        let full = Path(CGRect(origin: .zero, size: size))
        guard let pose else {
            context.fill(full, with: .linearGradient(Gradient(colors: [sky.zenith, sky.horizon]), startPoint: .zero, endPoint: CGPoint(x: 0, y: size.height)))
            return
        }
        guard let horizon else {
            context.fill(full, with: .color(pose.forward.z > 0 ? sky.zenith : sky.ground))
            return
        }
        let center = CGPoint(x: size.width / 2, y: size.height / 2)
        let p = CGPoint(x: center.x + CGFloat(horizon.pointU), y: center.y + CGFloat(horizon.pointV))
        let up = CGPoint(x: CGFloat(horizon.skyU), y: CGFloat(horizon.skyV))
        let along = CGPoint(x: -up.y, y: up.x)
        let reach = 2 * (size.width + size.height)

        context.fill(
            full,
            with: .linearGradient(
                Gradient(colors: [sky.horizon, sky.zenith]),
                startPoint: p,
                endPoint: CGPoint(x: p.x + up.x * size.height, y: p.y + up.y * size.height)
            )
        )

        let a = CGPoint(x: p.x - along.x * reach, y: p.y - along.y * reach)
        let b = CGPoint(x: p.x + along.x * reach, y: p.y + along.y * reach)
        var ground = Path()
        ground.move(to: a)
        ground.addLine(to: b)
        ground.addLine(to: CGPoint(x: b.x - up.x * reach, y: b.y - up.y * reach))
        ground.addLine(to: CGPoint(x: a.x - up.x * reach, y: a.y - up.y * reach))
        ground.closeSubpath()
        context.fill(ground, with: .color(sky.ground))
    }

    private func drawHorizon(
        in context: inout GraphicsContext,
        size: CGSize,
        h: HorizonLine,
        project: (Double, Double) -> CGPoint?,
        labels: FormatLabels
    ) {
        let center = CGPoint(x: size.width / 2, y: size.height / 2)
        let p = CGPoint(x: center.x + CGFloat(h.pointU), y: center.y + CGFloat(h.pointV))
        let along = CGPoint(x: CGFloat(-h.skyV), y: CGFloat(h.skyU))
        let sky = CGPoint(x: CGFloat(h.skyU), y: CGFloat(h.skyV))
        let reach = size.width + size.height

        var line = Path()
        line.move(to: CGPoint(x: p.x - along.x * reach, y: p.y - along.y * reach))
        line.addLine(to: CGPoint(x: p.x + along.x * reach, y: p.y + along.y * reach))
        context.stroke(line, with: .color(.white.opacity(0.6)), lineWidth: 1.5)

        for az in stride(from: 0, to: 360, by: 5) {
            guard let pt = project(Double(az), 0.0),
                  pt.x >= -48, pt.x <= size.width + 48,
                  pt.y >= -48, pt.y <= size.height + 48 else { continue }
            let len: CGFloat = az % 45 == 0 ? 14 : (az % 15 == 0 ? 9 : 5)
            var tick = Path()
            tick.move(to: pt)
            tick.addLine(to: CGPoint(x: pt.x + sky.x * len, y: pt.y + sky.y * len))
            context.stroke(tick, with: .color(.white.opacity(0.85)), lineWidth: 1.5)

            if az % 15 == 0 {
                let text = az % 45 == 0 ? SunFormat.compass(Double(az), labels: labels) : "\(az)°"
                let anchor = CGPoint(x: pt.x - sky.x * 16, y: pt.y - sky.y * 16)
                drawShadowText(
                    in: &context,
                    text: text,
                    at: anchor,
                    color: az % 45 == 0 ? .white : .white.opacity(0.8),
                    font: az % 45 == 0 ? .system(size: 15, weight: .bold) : .system(size: 12).monospacedDigit()
                )
            }
        }
    }

    static func compassDockY(canvasHeight: CGFloat, bottomObstacleHeight: CGFloat) -> CGFloat {
        max(60, canvasHeight - bottomObstacleHeight - 36)
    }

    static func shouldDockCompassTape(
        horizon: HorizonLine?,
        pose: CameraPose,
        canvasSize: CGSize,
        bottomObstacleHeight: CGFloat
    ) -> Bool {
        let dockY = compassDockY(canvasHeight: canvasSize.height, bottomObstacleHeight: bottomObstacleHeight)
        if let horizon {
            let offset = horizon.skyU * horizon.pointU + horizon.skyV * horizon.pointV
            if horizon.skyV < -0.1 {
                let centerHorizonY = canvasSize.height / 2 + CGFloat(offset / horizon.skyV)
                return centerHorizonY > dockY
            }
            let halfMinSpan = Double(min(canvasSize.width, canvasSize.height)) * 0.5
            return pose.forward.z > 0 && abs(offset) > halfMinSpan
        }
        return pose.forward.z > 0
    }

    static func dockedCompassHeading(for pose: CameraPose) -> Double {
        let f = pose.forward
        if hypot(f.x, f.y) > 0.2 {
            return norm360(atan2(f.x, f.y) * 180.0 / Double.pi)
        }
        let fallback = pose.forward.z >= 0 ? -pose.up : pose.up
        return norm360(atan2(fallback.x, fallback.y) * 180.0 / Double.pi)
    }

    private func drawDockedCompassTape(
        in context: inout GraphicsContext,
        size: CGSize,
        pose: CameraPose,
        focalPx: Double,
        y: CGFloat,
        labels: FormatLabels
    ) {
        let heading = Self.dockedCompassHeading(for: pose)
        var line = Path()
        line.move(to: CGPoint(x: 0, y: y))
        line.addLine(to: CGPoint(x: size.width, y: y))
        context.stroke(line, with: .color(.white.opacity(0.6)), lineWidth: 1.5)

        for az in stride(from: 0, to: 360, by: 5) {
            let dAz = wrap180(Double(az) - heading)
            guard abs(dAz) < 85.0 else { continue }
            let x = size.width / 2 + CGFloat(focalPx * tan(dAz * Double.pi / 180.0))
            guard x >= -24, x <= size.width + 24 else { continue }

            let len: CGFloat = az % 45 == 0 ? 14 : (az % 15 == 0 ? 9 : 5)
            var tick = Path()
            tick.move(to: CGPoint(x: x, y: y))
            tick.addLine(to: CGPoint(x: x, y: y - len))
            context.stroke(tick, with: .color(.white.opacity(0.85)), lineWidth: 1.5)

            if az % 15 == 0, x >= 18, x <= size.width - 18 {
                let text = az % 45 == 0 ? SunFormat.compass(Double(az), labels: labels) : "\(az)°"
                drawShadowText(
                    in: &context,
                    text: text,
                    at: CGPoint(x: x, y: y + 16),
                    color: az % 45 == 0 ? .white : .white.opacity(0.85),
                    font: az % 45 == 0 ? .system(size: 15, weight: .bold) : .system(size: 12).monospacedDigit()
                )
            }
        }
    }

    private func drawSunPath(
        in context: inout GraphicsContext,
        path: SunPath,
        project: (Double, Double) -> CGPoint?,
        sunriseText: String?,
        sunsetText: String?
    ) {
        guard path.count >= 2 else { return }
        var above = Path()
        var below = Path()
        var lastAbove = -2
        var lastBelow = -2
        var prev = project(path.azimuths[0], path.altitudes[0])

        for i in 1..<path.count {
            let curr = project(path.azimuths[i], path.altitudes[i])
            if let a = prev, let b = curr {
                let isAbove = path.altitudes[i - 1] + path.altitudes[i] >= 0
                if isAbove {
                    if lastAbove != i - 1 { above.move(to: a) }
                    above.addLine(to: b)
                    lastAbove = i
                } else {
                    if lastBelow != i - 1 { below.move(to: a) }
                    below.addLine(to: b)
                    lastBelow = i
                }
            }
            prev = curr
        }

        context.stroke(above, with: .color(PhaseColors.sun.opacity(0.25)), style: StrokeStyle(lineWidth: 9, lineCap: .round))
        context.stroke(above, with: .color(PhaseColors.sun), style: StrokeStyle(lineWidth: 3, lineCap: .round))
        context.stroke(below, with: .color(.white.opacity(0.5)), style: StrokeStyle(lineWidth: 2, dash: [8, 7]))

        for mark in path.hours {
            guard let pt = project(mark.direction.azimuth, mark.direction.altitude) else { continue }
            let up = mark.direction.altitude >= 0
            context.fill(
                Path(ellipseIn: CGRect(x: pt.x - 3, y: pt.y - 3, width: 6, height: 6)),
                with: .color(up ? .white : .white.opacity(0.5))
            )
            if mark.direction.altitude > -12 {
                drawShadowText(
                    in: &context,
                    text: mark.label,
                    at: CGPoint(x: pt.x + 22, y: pt.y - 10),
                    color: .white.opacity(up ? 1.0 : 0.6),
                    font: .system(size: 12).monospacedDigit()
                )
            }
        }

        let horizonMarks: [(PathMark, String?)] = [
            path.sunrise.map { ($0, sunriseText) },
            path.sunset.map { ($0, sunsetText) },
        ].compactMap { $0 }

        for (mark, text) in horizonMarks {
            guard let pt = project(mark.direction.azimuth, mark.direction.altitude) else { continue }
            let dot = Path(ellipseIn: CGRect(x: pt.x - 6, y: pt.y - 6, width: 12, height: 12))
            context.fill(dot, with: .color(PhaseColors.horizonEvent))
            context.stroke(dot, with: .color(.white), lineWidth: 1.5)
            if let text {
                drawShadowText(
                    in: &context,
                    text: text,
                    at: CGPoint(x: pt.x, y: pt.y + 18),
                    color: PhaseColors.horizonEvent,
                    font: .system(size: 12, weight: .semibold).monospacedDigit()
                )
            }
        }
    }

    private func drawSun(in context: inout GraphicsContext, at point: CGPoint, label: String, pulse: Double) {
        let glow: CGFloat = 48
        context.fill(
            Path(ellipseIn: CGRect(x: point.x - glow, y: point.y - glow, width: glow * 2, height: glow * 2)),
            with: .radialGradient(Gradient(colors: [PhaseColors.sun.opacity(0.6), .clear]), center: point, startRadius: 0, endRadius: glow)
        )
        let r: CGFloat = 13
        if pulse > 0 {
            let pr = r + CGFloat(pulse) * 44
            let ring = Path(ellipseIn: CGRect(x: point.x - pr, y: point.y - pr, width: pr * 2, height: pr * 2))
            context.stroke(ring, with: .color(PhaseColors.sun.opacity(1.0 - pulse)), lineWidth: 3)
        }
        let disc = Path(ellipseIn: CGRect(x: point.x - r, y: point.y - r, width: r * 2, height: r * 2))
        context.fill(disc, with: .color(PhaseColors.sun))
        context.stroke(disc, with: .color(.white), lineWidth: 2)
        drawShadowText(in: &context, text: label, at: CGPoint(x: point.x, y: point.y + r + 16), color: .white, font: .system(size: 14, weight: .bold).monospacedDigit())
    }

    private func drawEdgeArrow(in context: inout GraphicsContext, size: CGSize, angle: Double, pulse: Double) {
        let arrow = SunGuidance.edgeArrow(width: Double(size.width), height: Double(size.height), margin: 40, angleDegrees: angle)
        let tip = CGPoint(x: arrow.x, y: arrow.y)
        let grow = CGFloat(1.0 + 0.4 * sin(pulse * Double.pi))

        context.drawLayer { layer in
            layer.translateBy(x: tip.x, y: tip.y)
            layer.rotate(by: .degrees(arrow.angleDegrees))
            layer.scaleBy(x: grow, y: grow)
            var head = Path()
            head.move(to: .zero)
            head.addLine(to: CGPoint(x: -14, y: 24))
            head.addLine(to: CGPoint(x: 0, y: 17))
            head.addLine(to: CGPoint(x: 14, y: 24))
            head.closeSubpath()
            layer.stroke(head, with: .color(.black.opacity(0.45)), lineWidth: 5)
            layer.fill(head, with: .color(PhaseColors.sun))
        }

        let center = CGPoint(x: size.width / 2, y: size.height / 2)
        let dx = center.x - tip.x
        let dy = center.y - tip.y
        let dist = max(hypot(dx, dy), 1)
        let ix = dx / dist
        let iy = dy / dist
        let labelText = SunStrings.turnLabel(arrow.turn)
        let anchor = CGPoint(x: tip.x + ix * 52, y: tip.y + iy * 52)
        drawShadowText(in: &context, text: labelText, at: anchor, color: .white, font: .system(size: 15, weight: .semibold))
    }
}
