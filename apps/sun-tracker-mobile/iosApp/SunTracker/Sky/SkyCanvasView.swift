import PlainOssUI
import SunTrackerCore
import SwiftUI

struct SkyCanvasView: View {
    let place: Place
    let sun: SunPosition
    let skyDay: SkyDay
    let palette: SkyColors
    let arcTopRatio: CGFloat
    let horizonRatio: CGFloat
    let bandHeight: CGFloat
    let scrimBottom: CGFloat
    var horizonLabels: [(Double, String)]? = nil
    let onArcTap: (Int64) -> Void

    @Environment(\.plainReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase
    @State private var canvasSize: CGSize = .zero

    private static let discHiddenAltitude = -1.5
    private static let glowFadeAltitude = -18.0
    #if DEBUG
    private static let isUITest = ProcessInfo.processInfo.arguments.contains("--uitest")
    #else
    private static let isUITest = false
    #endif

    var body: some View {
        let shouldTwinkle = !reduceMotion && !Self.isUITest && palette.starAlpha > 0.01
        let labels = SunStrings.formatLabels
        let cardinals: [(Double, String)] = [
            (0.0, labels.north),
            (90.0, labels.east),
            (180.0, labels.south),
            (270.0, labels.west),
        ]
        let resolvedHorizonLabels: [(Double, String)] = horizonLabels ?? skyDay.today.horizonEvents().map { ev in
            let az = SolarCalculator.position(epochMillis: ev.epochMillis, latitude: place.point.latitude, longitude: place.point.longitude).azimuth
            return (az, SunCalendar.formatTime(epochMillis: ev.epochMillis, zoneId: place.zoneId))
        }
        let zenith = Color(argb: palette.zenith)
        let horizonColor = Color(argb: palette.horizon)
        let starAlpha = palette.starAlpha

        ZStack {
            // 1. Static sky vertical gradient
            Canvas { context, size in
                guard size.width > 1, size.height > 1 else { return }
                let horizonY = size.height * horizonRatio
                let skyRect = CGRect(x: 0, y: 0, width: size.width, height: max(horizonY + 2, size.height))
                context.fill(
                    Path(skyRect),
                    with: .linearGradient(
                        Gradient(colors: [zenith, horizonColor]),
                        startPoint: .zero,
                        endPoint: CGPoint(x: 0, y: horizonY)
                    )
                )
            }

            // 2. Stars (only this layer redraws at 30fps while twinkling)
            if starAlpha > 0.01 {
                if shouldTwinkle {
                    TimelineView(.animation(minimumInterval: 1.0 / 30.0, paused: scenePhase != .active)) { timeline in
                        let t = timeline.date.timeIntervalSinceReferenceDate
                        let phase = (t.truncatingRemainder(dividingBy: 9.0) / 9.0) * 2.0 * Double.pi
                        starsCanvas(starAlpha: starAlpha, twinklePhase: phase)
                    }
                } else {
                    starsCanvas(starAlpha: starAlpha, twinklePhase: nil)
                }
            }

            // 3–11. Glow, scrim, arc, sun disc, hills, windows, horizon/cardinal labels, edge marker
            skyForegroundCanvas(cardinals: cardinals, horizonLabels: resolvedHorizonLabels)
        }
        .onGeometryChange(for: CGSize.self) { $0.size } action: { canvasSize = $0 }
        .contentShape(Rectangle())
        .onTapGesture { location in
            guard canvasSize.width > 0, canvasSize.height > 0 else { return }
            let horizonY = Double(canvasSize.height * horizonRatio)
            let arcTopY = Double(canvasSize.height * arcTopRatio)
            let frame = SkyFrame.forTrack(skyDay.track, latitude: place.point.latitude, width: Double(canvasSize.width), top: arcTopY, horizon: horizonY)
            let segments = SkyGeometry.arcSegments(track: skyDay.track, frame: frame)
            if let hitMillis = SkyGeometry.nearestArcTime(
                segments: segments,
                x: Double(location.x),
                y: Double(location.y),
                maxDistance: 40.0,
                visibleBottom: horizonY + Double(bandHeight)
            ) {
                onArcTap(hitMillis)
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(SunStrings.skyDescription(altitude: sun.altitude, azimuth: sun.azimuth, phase: SunPhase.of(altitude: sun.geometricAltitude)))
        .accessibilityAction(named: SunStrings.localized("sky_action_show_solar_noon")) {
            onArcTap(skyDay.today.solarNoonMillis)
        }
        .modifier(HorizonAccessibilityActions(sunrise: skyDay.today.sunrise, sunset: skyDay.today.sunset, onArcTap: onArcTap))
    }

    private func starsCanvas(starAlpha: Double, twinklePhase: Double?) -> some View {
        Canvas { context, size in
            guard size.width > 1, size.height > 1 else { return }
            let horizonY = size.height * horizonRatio
            for star in SkyStars.field {
                let sparkle = twinklePhase.map { 0.7 + 0.3 * sin(star.phase + $0 * Double(star.speed)) } ?? 0.85
                let fade = 1.0 - star.y * 0.6
                let alpha = clampDouble(starAlpha * sparkle * fade, 0.0, 1.0)
                let sx = CGFloat(star.x) * size.width
                let sy = CGFloat(star.y) * horizonY
                let r = CGFloat(star.radiusPt)
                context.fill(
                    Path(ellipseIn: CGRect(x: sx - r, y: sy - r, width: r * 2, height: r * 2)),
                    with: .color(.white.opacity(alpha))
                )
            }
        }
    }

    private func skyForegroundCanvas(
        cardinals: [(Double, String)],
        horizonLabels: [(Double, String)]
    ) -> some View {
        let glowColor = Color(argb: palette.glow)
        let starAlpha = palette.starAlpha
        let isDark = palette.isDark

        return Canvas { context, size in
            guard size.width > 1, size.height > 1 else { return }
            let horizonY = size.height * horizonRatio
            let arcTopY = min(size.height * arcTopRatio, max(24, horizonY - 32))
            let frame = SkyFrame.forTrack(
                skyDay.track,
                latitude: place.point.latitude,
                width: Double(size.width),
                top: Double(arcTopY),
                horizon: Double(horizonY)
            )
            let segments = SkyGeometry.arcSegments(track: skyDay.track, frame: frame)

            // 3. Sun glow
            let sunX = CGFloat(frame.x(azimuth: sun.azimuth))
            let sunY = CGFloat(frame.y(altitude: sun.altitude))
            let glowStrength = sun.altitude >= 0 ? 1.0 : clampDouble(1.0 - sun.altitude / Self.glowFadeAltitude, 0.0, 1.0)
            if glowStrength > 0.001 {
                let glowCenter = CGPoint(
                    x: min(max(sunX, 0), size.width),
                    y: sun.altitude >= 0 ? sunY : horizonY
                )
                let outerRadius = max(size.width, size.height) * 0.55
                context.fill(
                    Path(ellipseIn: CGRect(x: glowCenter.x - outerRadius, y: glowCenter.y - outerRadius, width: outerRadius * 2, height: outerRadius * 2)),
                    with: .radialGradient(
                        Gradient(colors: [glowColor.opacity(0.55 * glowStrength), .clear]),
                        center: glowCenter,
                        startRadius: 0,
                        endRadius: outerRadius
                    )
                )
                let innerRadius: CGFloat = 72
                context.fill(
                    Path(ellipseIn: CGRect(x: glowCenter.x - innerRadius, y: glowCenter.y - innerRadius, width: innerRadius * 2, height: innerRadius * 2)),
                    with: .radialGradient(
                        Gradient(colors: [glowColor.opacity(0.7 * glowStrength), .clear]),
                        center: glowCenter,
                        startRadius: 0,
                        endRadius: innerRadius
                    )
                )
            }

            // 4. Soft top scrim for hero text legibility
            let scrimTone = isDark ? Color.black.opacity(0.28) : Color.white.opacity(0.32)
            let scrimH = max(scrimBottom, 120)
            context.fill(
                Path(CGRect(x: 0, y: 0, width: size.width, height: scrimH)),
                with: .linearGradient(
                    Gradient(stops: [
                        .init(color: scrimTone, location: 0.0),
                        .init(color: scrimTone.opacity(0.5), location: 0.7),
                        .init(color: .clear, location: 1.0),
                    ]),
                    startPoint: .zero,
                    endPoint: CGPoint(x: 0, y: scrimH)
                )
            )

            // 5. Above-horizon sun arc
            for seg in segments where seg.aboveHorizon {
                let path = arcPath(for: seg)
                context.stroke(path, with: .color(.white.opacity(0.7)), style: StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
            }

            // 6. Sun disc (above hills)
            if sun.altitude > Self.discHiddenAltitude && frame.isInField(azimuth: sun.azimuth) {
                let warmth = clampDouble(sun.altitude / 12.0, 0.0, 1.0)
                let discArgb = SkyPalette.lerp(from: 0xFFFF8A3D, to: 0xFFFFC34D, fraction: warmth)
                let r: CGFloat = 13
                let disc = Path(ellipseIn: CGRect(x: sunX - r, y: sunY - r, width: r * 2, height: r * 2))
                context.fill(disc, with: .color(Color(argb: discArgb)))
                let cr = r * 0.55
                context.fill(Path(ellipseIn: CGRect(x: sunX - cr, y: sunY - cr, width: cr * 2, height: cr * 2)), with: .color(PhaseColors.sunCore.opacity(0.85)))
                context.stroke(disc, with: .color(.white.opacity(0.6)), lineWidth: 1.5)
            }

            // 7. Layered hills + night windows
            let nightness = clampDouble((starAlpha - 0.2) / 0.6, 0.0, 1.0)
            let hillInk: Argb = 0xFF04060D
            let step: CGFloat = 6
            for (index, layer) in SkyLandscape.layers.enumerated() {
                let base = horizonY + bandHeight * CGFloat(layer.baseFraction)
                let amp = CGFloat(layer.amplitudePt)
                func ridgeY(_ x: CGFloat) -> CGFloat {
                    base - amp * CGFloat(SkyLandscape.ridge(x: Double(x / size.width), seed: layer.seed))
                }
                var path = Path()
                path.move(to: CGPoint(x: 0, y: size.height))
                var x: CGFloat = 0
                while x < size.width + step {
                    path.addLine(to: CGPoint(x: x, y: ridgeY(x)))
                    x += step
                }
                path.addLine(to: CGPoint(x: size.width, y: size.height))
                path.closeSubpath()

                let layerArgb = SkyPalette.lerp(from: palette.horizon, to: hillInk, fraction: layer.darkness)
                context.fill(path, with: .color(Color(argb: layerArgb)))

                if nightness > 0.01 {
                    for w in SkyLandscape.windows where w.layer == index {
                        let wx = CGFloat(w.x) * size.width
                        let wy = ridgeY(wx) + CGFloat(w.depthPt)
                        let halo = Path(ellipseIn: CGRect(x: wx - 4, y: wy - 4, width: 8, height: 8))
                        context.fill(halo, with: .color(Color(hex: 0xFFC66E, alpha: 0.18 * nightness)))
                        context.fill(Path(CGRect(x: wx - 0.8, y: wy - 1.1, width: 1.6, height: 2.2)), with: .color(Color(hex: 0xFFC66E, alpha: 0.9 * nightness)))
                    }
                }
            }

            // 8. Below-horizon dashed arc clipped inside landscape band
            context.drawLayer { layerCtx in
                layerCtx.clip(to: Path(CGRect(x: 0, y: 0, width: size.width, height: horizonY + bandHeight)))
                for seg in segments where !seg.aboveHorizon {
                    let path = arcPath(for: seg)
                    layerCtx.stroke(path, with: .color(.white.opacity(0.28)), style: StrokeStyle(lineWidth: 1.5, lineCap: .round, dash: [3, 6]))
                }
            }

            if sun.altitude <= Self.discHiddenAltitude && frame.isInField(azimuth: sun.azimuth) && sunY < horizonY + bandHeight {
                let ring = Path(ellipseIn: CGRect(x: sunX - 6, y: sunY - 6, width: 12, height: 12))
                context.stroke(ring, with: .color(.white.opacity(0.55)), lineWidth: 1.5)
            }

            // 9. Horizon sunrise/sunset ticks & times
            for (az, text) in horizonLabels where frame.isInField(azimuth: az) {
                let hx = CGFloat(frame.x(azimuth: az))
                var tick = Path()
                tick.move(to: CGPoint(x: hx, y: horizonY - 5))
                tick.addLine(to: CGPoint(x: hx, y: horizonY + 3))
                context.stroke(tick, with: .color(.white.opacity(0.7)), style: StrokeStyle(lineWidth: 1.5, lineCap: .round))

                let resolved = context.resolve(
                    Text(text)
                        .font(.system(size: 12, weight: .medium).monospacedDigit())
                        .foregroundStyle(.white)
                )
                let tw = resolved.measure(in: CGSize(width: 100, height: 24)).width
                let cx = min(max(hx, 4 + tw / 2), size.width - 4 - tw / 2)
                context.draw(resolved, at: CGPoint(x: cx, y: horizonY + 14), anchor: .center)
            }

            // 10. Cardinal letters just above horizon
            for (az, letter) in cardinals where frame.isInField(azimuth: az) {
                let cx = min(max(CGFloat(frame.x(azimuth: az)), 14), size.width - 14)
                let resolved = context.resolve(
                    Text(letter)
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(.white.opacity(0.8))
                )
                context.draw(resolved, at: CGPoint(x: cx, y: horizonY - 14), anchor: .center)
            }

            // 11. Off-field edge marker
            if !frame.isInField(azimuth: sun.azimuth) {
                let left = sunX < size.width / 2
                let inset: CGFloat = 14
                let ex = left ? inset : size.width - inset
                let dir: CGFloat = left ? -1 : 1
                let ey = min(max(sunY, arcTopY), horizonY)
                let arrow: CGFloat = 7
                let dot = Path(ellipseIn: CGRect(x: ex - dir * arrow - 6, y: ey - 6, width: 12, height: 12))
                context.fill(dot, with: .color(PhaseColors.sun))
                var tri = Path()
                tri.move(to: CGPoint(x: ex + dir * arrow * 0.6, y: ey))
                tri.addLine(to: CGPoint(x: ex - dir * arrow * 0.1, y: ey - arrow * 0.6))
                tri.addLine(to: CGPoint(x: ex - dir * arrow * 0.1, y: ey + arrow * 0.6))
                tri.closeSubpath()
                context.fill(tri, with: .color(.white.opacity(0.85)))
            }
        }
    }

    private func arcPath(for seg: ArcSegment) -> Path {
        var path = Path()
        guard let first = seg.points.first else { return path }
        path.move(to: CGPoint(x: first.x, y: first.y))
        for pt in seg.points.dropFirst() {
            path.addLine(to: CGPoint(x: pt.x, y: pt.y))
        }
        return path
    }
}

private struct HorizonAccessibilityActions: ViewModifier {
    let sunrise: Int64?
    let sunset: Int64?
    let onArcTap: (Int64) -> Void

    func body(content: Content) -> some View {
        content
            .modifier(OptionalActionModifier(name: SunStrings.localized("sky_action_show_sunrise"), target: sunrise, action: onArcTap))
            .modifier(OptionalActionModifier(name: SunStrings.localized("sky_action_show_sunset"), target: sunset, action: onArcTap))
    }
}

private struct OptionalActionModifier: ViewModifier {
    let name: String
    let target: Int64?
    let action: (Int64) -> Void

    func body(content: Content) -> some View {
        if let target {
            content.accessibilityAction(named: name) { action(target) }
        } else {
            content
        }
    }
}
