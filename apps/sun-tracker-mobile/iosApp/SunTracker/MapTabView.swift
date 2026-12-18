import CoreLocation
import MapKit
import PlainOssUI
import QuartzCore
import SunTrackerShared
import SwiftUI
import UIKit

typealias SunMapStyle = SunTrackerShared.MapStyle

// MARK: - MapKit Style & Camera Helpers

private struct MapOverlayColors {
    let ink: UIColor
    let halo: UIColor
    let shadow: UIColor
    let pin: UIColor
    let sunrise = UIColor(red: 0xF0 / 255.0, green: 0x8A / 255.0, blue: 0x3C / 255.0, alpha: 1)
    let sunset = UIColor(red: 0xE0 / 255.0, green: 0x60 / 255.0, blue: 0x7E / 255.0, alpha: 1)
    let sun = UIColor(red: 0xFF / 255.0, green: 0xC3 / 255.0, blue: 0x4D / 255.0, alpha: 1)

    static func forStyle(_ style: SunMapStyle) -> MapOverlayColors {
        switch MapStyles.shared.resolve(style: style) {
        case .streets:
            return MapOverlayColors(
                ink: UIColor(red: 0x15 / 255.0, green: 0x1A / 255.0, blue: 0x2B / 255.0, alpha: 1),
                halo: .white,
                shadow: UIColor(red: 0x3B / 255.0, green: 0x4B / 255.0, blue: 0xA8 / 255.0, alpha: 1),
                pin: UIColor(red: 0xB4 / 255.0, green: 0x5F / 255.0, blue: 0x00 / 255.0, alpha: 1)
            )
        case .dark:
            return MapOverlayColors(
                ink: UIColor(red: 0xEE / 255.0, green: 0xF0 / 255.0, blue: 0xF8 / 255.0, alpha: 1),
                halo: UIColor(red: 0x0B / 255.0, green: 0x0F / 255.0, blue: 0x1E / 255.0, alpha: 1),
                shadow: UIColor(red: 0xB6 / 255.0, green: 0xBE / 255.0, blue: 0xFF / 255.0, alpha: 1),
                pin: UIColor(red: 0xFF / 255.0, green: 0xB5 / 255.0, blue: 0x47 / 255.0, alpha: 1)
            )
        case .satellite:
            return MapOverlayColors(
                ink: .white,
                halo: UIColor(white: 0, alpha: 0.9),
                shadow: UIColor(red: 0xD6 / 255.0, green: 0xDC / 255.0, blue: 0xFF / 255.0, alpha: 1),
                pin: UIColor(red: 0xFF / 255.0, green: 0xB5 / 255.0, blue: 0x47 / 255.0, alpha: 1)
            )
        }
    }
}

private extension PointF {
    var cgPoint: CGPoint { CGPoint(x: CGFloat(x), y: CGFloat(y)) }
}

private extension CGPoint {
    var pointF: PointF { PointF(x: Float(x), y: Float(y)) }
}

private extension CGRect {
    var boundsF: BoundsF {
        BoundsF(left: Float(minX), top: Float(minY), right: Float(maxX), bottom: Float(maxY))
    }
}

/// Imperative handle bridging SwiftUI map actions (focus, reset north, retry) to the underlying MKMapView.
@MainActor
final class SunMapHandle: ObservableObject {
    fileprivate weak var coordinator: SunMapContainerView.Coordinator?

    func focus(point: GeoPoint, zoom: Double, animated: Bool = true) {
        coordinator?.focus(point: point, zoom: zoom, animated: animated)
    }

    func resetNorth() {
        coordinator?.resetNorth()
    }

    func retryStyle() {
        coordinator?.retryStyle()
    }

    func currentCameraTarget() -> GeoPoint? {
        coordinator?.cameraTarget()
    }
}

/// Transparent CoreGraphics overlay redrawn synchronously inside `mapViewDidChangeVisibleRegion`.
final class SunOverlayUIView: UIView {
    struct RenderData {
        var sun: SunState
        var day: DayOverlay
        var mapStyle: SunMapStyle
        var followCamera: Bool
        var pending: GeoPoint?
        var dragPoint: GeoPoint?
        var showHandle: Bool
        var visibleRect: CGRect
        var offline: Bool
    }

    private weak var mapView: MKMapView?
    private var renderData: RenderData?
    private var lastCardinals: [(String, Double)] = []
    private var lastLocaleId: String = ""

    fileprivate var currentPinScreen: CGPoint?
    fileprivate var currentHandleScreen: CGPoint?

    override init(frame: CGRect) {
        super.init(frame: frame)
        isUserInteractionEnabled = false
        isOpaque = false
        backgroundColor = .clear
        contentMode = .redraw
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    func sync(mapView: MKMapView, data: RenderData) {
        self.mapView = mapView
        self.renderData = data
        refreshScreenHandles(mapView: mapView, data: data)
        setNeedsDisplay()
    }

    private func refreshScreenHandles(mapView: MKMapView, data: RenderData) {
        guard let pinGeo = activePinPoint(mapView: mapView, data: data) else {
            currentPinScreen = nil
            currentHandleScreen = nil
            return
        }
        let pinPt = mapView.convert(
            CLLocationCoordinate2D(latitude: pinGeo.latitude, longitude: pinGeo.longitude),
            toPointTo: self
        )
        currentPinScreen = pinPt
        currentHandleScreen = data.showHandle
            ? CGPoint(x: pinPt.x, y: pinPt.y + CGFloat(PinDragMath.shared.HANDLE_OFFSET_DP))
            : nil
    }

    private func activePinPoint(mapView: MKMapView, data: RenderData) -> GeoPoint? {
        if let drag = data.dragPoint { return drag }
        if data.followCamera {
            let visible = data.visibleRect
            let center = visible.width > 0 && visible.height > 0
                ? CGPoint(x: visible.midX, y: visible.midY)
                : CGPoint(x: bounds.midX, y: bounds.midY)
            let coord = mapView.convert(center, toCoordinateFrom: self)
            guard coord.latitude.isFinite && coord.longitude.isFinite else { return nil }
            return GeoPoint(
                latitude: min(max(coord.latitude, -90.0), 90.0),
                longitude: min(max(coord.longitude, -180.0), 180.0)
            )
        }
        return data.sun.place.point
    }

    private func cardinalsList() -> [(String, Double)] {
        let localeId = Locale.current.identifier
        if localeId != lastLocaleId || lastCardinals.isEmpty {
            lastLocaleId = localeId
            lastCardinals = [0.0, 90.0, 180.0, 270.0].map { (Format.shared.compass(azimuth: $0), $0) }
        }
        return lastCardinals
    }

    override func draw(_ rect: CGRect) {
        guard let ctx = UIGraphicsGetCurrentContext(),
              let mapView,
              let data = renderData else { return }

        // Note: intentionally no opaque fill when `data.offline == true`, preserving cached tiles underneath.
        guard let pinGeo = activePinPoint(mapView: mapView, data: data) else { return }
        let centerCG = mapView.convert(
            CLLocationCoordinate2D(latitude: pinGeo.latitude, longitude: pinGeo.longitude),
            toPointTo: self
        )
        guard centerCG.x.isFinite && centerCG.y.isFinite else { return }
        currentPinScreen = centerCG
        currentHandleScreen = data.showHandle
            ? CGPoint(x: centerCG.x, y: centerCG.y + CGFloat(PinDragMath.shared.HANDLE_OFFSET_DP))
            : nil

        let center = centerCG.pointF
        let bearing = mapView.camera.heading
        let visibleBounds = (data.visibleRect.width > 0 && data.visibleRect.height > 0)
            ? data.visibleRect.boundsF
            : bounds.boundsF
        let ring = CGFloat(MapGeometry.shared.ringRadius(
            center: center,
            visible: visibleBounds,
            minPx: 72,
            maxPx: 150
        ))
        let colors = MapOverlayColors.forStyle(data.mapStyle)

        drawCompassRing(ctx: ctx, center: center, ring: ring, bearing: bearing, colors: colors)
        drawDayPath(ctx: ctx, center: center, ring: ring, bearing: bearing, day: data.day)
        drawRays(ctx: ctx, center: center, ring: ring, bearing: bearing, sun: data.sun, day: data.day, colors: colors)
        drawPoleShadow(ctx: ctx, mapView: mapView, pinGeo: pinGeo, center: center, sun: data.sun, day: data.day, colors: colors)

        if data.showHandle {
            drawPinHandle(ctx: ctx, center: centerCG, colors: colors)
        }
        drawPin(ctx: ctx, center: centerCG, colors: colors)

        if let pending = data.pending {
            let pendingCG = mapView.convert(
                CLLocationCoordinate2D(latitude: pending.latitude, longitude: pending.longitude),
                toPointTo: self
            )
            if pendingCG.x.isFinite && pendingCG.y.isFinite {
                drawPendingPin(ctx: ctx, at: pendingCG, colors: colors)
            }
        }
    }

    private func drawCompassRing(
        ctx: CGContext,
        center: PointF,
        ring: CGFloat,
        bearing: Double,
        colors: MapOverlayColors
    ) {
        let ringRect = CGRect(
            x: CGFloat(center.x) - ring,
            y: CGFloat(center.y) - ring,
            width: ring * 2,
            height: ring * 2
        )
        ctx.saveGState()
        ctx.setStrokeColor(colors.halo.withAlphaComponent(0.35).cgColor)
        ctx.setLineWidth(3)
        ctx.strokeEllipse(in: ringRect)

        ctx.setStrokeColor(colors.ink.withAlphaComponent(0.35).cgColor)
        ctx.setLineWidth(1)
        ctx.strokeEllipse(in: ringRect)

        ctx.setLineCap(.round)
        for deg in stride(from: 0, to: 360, by: 15) {
            let major = deg % 90 == 0
            let length: Float = major ? 9 : 4
            let a = MapGeometry.shared.polar(center: center, radius: Float(ring) - length, azimuth: Double(deg), bearing: bearing).cgPoint
            let b = MapGeometry.shared.polar(center: center, radius: Float(ring), azimuth: Double(deg), bearing: bearing).cgPoint
            ctx.setStrokeColor(colors.ink.withAlphaComponent(major ? 0.7 : 0.35).cgColor)
            ctx.setLineWidth(major ? 1.5 : 1)
            ctx.beginPath()
            ctx.move(to: a)
            ctx.addLine(to: b)
            ctx.strokePath()
        }

        let shadow = haloShadow(colors.halo)
        for (name, az) in cardinalsList() {
            let pos = MapGeometry.shared.polar(center: center, radius: Float(ring) - 20, azimuth: az, bearing: bearing).cgPoint
            drawLabel(
                name,
                at: pos,
                font: .systemFont(ofSize: 12, weight: .semibold),
                color: az == 0.0 ? colors.sunset : colors.ink,
                halo: shadow
            )
        }
        ctx.restoreGState()
    }

    private func drawDayPath(
        ctx: CGContext,
        center: PointF,
        ring: CGFloat,
        bearing: Double,
        day: DayOverlay
    ) {
        let range = (day.maxAltitude - day.minAltitude) > 0.1 ? (day.maxAltitude - day.minAltitude) : 1.0
        ctx.saveGState()
        ctx.setLineCap(.round)
        for run in day.path {
            guard run.count >= 2 else { continue }
            for idx in 0..<(run.count - 1) {
                let a = run[idx]
                let b = run[idx + 1]
                let rawF = ((a.altitude + b.altitude) / 2.0 - day.minAltitude) / range
                let f = CGFloat(min(max(rawF, 0.0), 1.0))
                let width = 2 + 6 * f
                let from = MapGeometry.shared.polar(center: center, radius: Float(ring), azimuth: a.azimuth, bearing: bearing).cgPoint
                let to = MapGeometry.shared.polar(center: center, radius: Float(ring), azimuth: b.azimuth, bearing: bearing).cgPoint

                ctx.setStrokeColor(UIColor.black.withAlphaComponent(0.18).cgColor)
                ctx.setLineWidth(width + 2)
                ctx.beginPath()
                ctx.move(to: from)
                ctx.addLine(to: to)
                ctx.strokePath()

                let segColor = PhasePalette.uiColor(of: a.phase).withAlphaComponent(0.45 + 0.55 * f)
                ctx.setStrokeColor(segColor.cgColor)
                ctx.setLineWidth(width)
                ctx.beginPath()
                ctx.move(to: from)
                ctx.addLine(to: to)
                ctx.strokePath()
            }
        }
        ctx.restoreGState()
    }

    private func drawRays(
        ctx: CGContext,
        center: PointF,
        ring: CGFloat,
        bearing: Double,
        sun: SunState,
        day: DayOverlay,
        colors: MapOverlayColors
    ) {
        let shadow = haloShadow(colors.halo)
        let centerCG = center.cgPoint

        ctx.saveGState()
        ctx.setLineCap(.round)

        let events: [(TimedBearing?, UIColor, String)] = [
            (day.sunrise, colors.sunrise, "↑"),
            (day.sunset, colors.sunset, "↓"),
        ]
        for (maybeEvent, color, arrow) in events {
            guard let event = maybeEvent else { continue }
            let endPt = MapGeometry.shared.polar(center: center, radius: Float(ring), azimuth: event.azimuth, bearing: bearing).cgPoint
            ctx.saveGState()
            ctx.setStrokeColor(color.cgColor)
            ctx.setLineWidth(2)
            ctx.setLineDash(phase: 0, lengths: [6, 5])
            ctx.beginPath()
            ctx.move(to: centerCG)
            ctx.addLine(to: endPt)
            ctx.strokePath()
            ctx.restoreGState()

            let labelPos = MapGeometry.shared.polar(center: center, radius: Float(ring) + 22, azimuth: event.azimuth, bearing: bearing).cgPoint
            drawLabel(
                "\(arrow) \(event.time)",
                at: labelPos,
                font: .monospacedDigitSystemFont(ofSize: 12, weight: .medium),
                color: color,
                halo: shadow
            )
        }

        let pos = sun.sun
        let sunDot = MapGeometry.shared.polar(center: center, radius: Float(ring), azimuth: pos.azimuth, bearing: bearing).cgPoint
        if pos.isUp {
            ctx.setStrokeColor(colors.sun.cgColor)
            ctx.setLineWidth(2.5)
            ctx.beginPath()
            ctx.move(to: centerCG)
            ctx.addLine(to: sunDot)
            ctx.strokePath()

            if let sh = sun.shadow {
                let shPt = MapGeometry.shared.polar(center: center, radius: Float(ring), azimuth: sh.azimuth, bearing: bearing).cgPoint
                ctx.saveGState()
                ctx.setStrokeColor(colors.shadow.withAlphaComponent(0.6).cgColor)
                ctx.setLineWidth(1.5)
                ctx.setLineDash(phase: 0, lengths: [6, 5])
                ctx.beginPath()
                ctx.move(to: centerCG)
                ctx.addLine(to: shPt)
                ctx.strokePath()
                ctx.restoreGState()
            }

            ctx.setFillColor(colors.halo.cgColor)
            ctx.fillEllipse(in: CGRect(x: sunDot.x - 10, y: sunDot.y - 10, width: 20, height: 20))
            ctx.setFillColor(colors.sun.cgColor)
            ctx.fillEllipse(in: CGRect(x: sunDot.x - 8, y: sunDot.y - 8, width: 16, height: 16))
        } else {
            ctx.setStrokeColor(colors.sun.withAlphaComponent(0.7).cgColor)
            ctx.setLineWidth(2)
            ctx.strokeEllipse(in: CGRect(x: sunDot.x - 6, y: sunDot.y - 6, width: 12, height: 12))
        }

        ctx.restoreGState()
    }

    private func drawPoleShadow(
        ctx: CGContext,
        mapView: MKMapView,
        pinGeo: GeoPoint,
        center: PointF,
        sun: SunState,
        day: DayOverlay,
        colors: MapOverlayColors
    ) {
        let viewBounds = bounds
        let boundsF = viewBounds.boundsF
        let centerCG = center.cgPoint
        let shadowAttr = haloShadow(colors.halo)

        var tips: [PointF] = []
        tips.reserveCapacity(day.sweep.count)
        for s in day.sweep {
            let dest = pinGeo.destination(bearing: s.azimuth, meters: s.length)
            let pt = mapView.convert(CLLocationCoordinate2D(latitude: dest.latitude, longitude: dest.longitude), toPointTo: self)
            guard pt.x.isFinite && pt.y.isFinite else { break }
            tips.append(pt.pointF)
        }

        ctx.saveGState()
        if tips.count == day.sweep.count && !tips.isEmpty {
            ctx.setStrokeColor(colors.shadow.withAlphaComponent(0.18).cgColor)
            ctx.setLineWidth(1.5)
            for tip in tips {
                if let clipped = MapGeometry.shared.clip(a: center, b: tip, bounds: boundsF),
                   let a = clipped.first?.cgPoint, let b = clipped.second?.cgPoint {
                    ctx.beginPath()
                    ctx.move(to: a)
                    ctx.addLine(to: b)
                    ctx.strokePath()
                }
            }

            ctx.setStrokeColor(colors.shadow.withAlphaComponent(0.65).cgColor)
            ctx.setLineWidth(2)
            ctx.setLineCap(.round)
            ctx.setLineJoin(.round)
            ctx.beginPath()
            ctx.move(to: tips[0].cgPoint)
            for tip in tips.dropFirst() {
                ctx.addLine(to: tip.cgPoint)
            }
            ctx.strokePath()

            let spaced = MapGeometry.shared.spacedIndices(points: tips, minDistance: 22)
            for idxNum in spaced {
                let i = idxNum.intValue
                guard i >= 0 && i < tips.count else { continue }
                let tip = tips[i]
                if boundsF.contains(point: tip) {
                    let tipCG = tip.cgPoint
                    ctx.setFillColor(colors.shadow.cgColor)
                    ctx.fillEllipse(in: CGRect(x: tipCG.x - 2.5, y: tipCG.y - 2.5, width: 5, height: 5))
                    let dx = tipCG.x - centerCG.x
                    let dy = tipCG.y - centerCG.y
                    let away = max(hypot(dx, dy), 1)
                    let labelPt = CGPoint(x: tipCG.x + dx / away * 12, y: tipCG.y + dy / away * 12)
                    drawLabel(
                        day.sweep[i].hourLabel,
                        at: labelPt,
                        font: .monospacedDigitSystemFont(ofSize: 10, weight: .regular),
                        color: colors.shadow,
                        halo: shadowAttr
                    )
                }
            }
        }

        guard let activeShadow = sun.shadow else {
            ctx.restoreGState()
            return
        }
        let dest = pinGeo.destination(bearing: activeShadow.azimuth, meters: activeShadow.length)
        let tipCG = mapView.convert(CLLocationCoordinate2D(latitude: dest.latitude, longitude: dest.longitude), toPointTo: self)
        guard tipCG.x.isFinite && tipCG.y.isFinite else {
            ctx.restoreGState()
            return
        }
        let tipF = tipCG.pointF
        guard let clipped = MapGeometry.shared.clip(a: center, b: tipF, bounds: boundsF.deflate(delta: 16)),
              let start = clipped.first?.cgPoint,
              let end = clipped.second?.cgPoint else {
            ctx.restoreGState()
            return
        }

        ctx.setLineCap(.round)
        ctx.setStrokeColor(colors.halo.withAlphaComponent(0.7).cgColor)
        ctx.setLineWidth(8)
        ctx.beginPath()
        ctx.move(to: start)
        ctx.addLine(to: end)
        ctx.strokePath()

        ctx.setStrokeColor(colors.shadow.cgColor)
        ctx.setLineWidth(5)
        ctx.beginPath()
        ctx.move(to: start)
        ctx.addLine(to: end)
        ctx.strokePath()

        if hypot(end.x - tipCG.x, end.y - tipCG.y) > 0.5 {
            let angle = atan2(tipCG.y - centerCG.y, tipCG.x - centerCG.x)
            drawArrowHead(ctx: ctx, at: end, angle: angle, color: colors.shadow)
            let dx = centerCG.x - end.x
            let dy = centerCG.y - end.y
            let dist = max(hypot(dx, dy), 1)
            let lx = end.x + (dx / dist) * 28
            let ly = end.y + (dy / dist) * 28
            let labelPt = CGPoint(x: lx, y: ly)
            drawLabel(
                Format.shared.length(meters: activeShadow.length, unit: sun.unit),
                at: labelPt,
                font: .monospacedDigitSystemFont(ofSize: 12, weight: .medium),
                color: colors.shadow,
                halo: shadowAttr
            )
        } else {
            ctx.setFillColor(colors.shadow.cgColor)
            ctx.fillEllipse(in: CGRect(x: tipCG.x - 4, y: tipCG.y - 4, width: 8, height: 8))
        }
        ctx.restoreGState()
    }

    private func drawArrowHead(ctx: CGContext, at: CGPoint, angle: CGFloat, color: UIColor) {
        let length: CGFloat = 12
        let spread: CGFloat = 0.5
        ctx.saveGState()
        ctx.setFillColor(color.cgColor)
        ctx.beginPath()
        ctx.move(to: at)
        ctx.addLine(to: CGPoint(x: at.x - length * cos(angle - spread), y: at.y - length * sin(angle - spread)))
        ctx.addLine(to: CGPoint(x: at.x - length * cos(angle + spread), y: at.y - length * sin(angle + spread)))
        ctx.closePath()
        ctx.fillPath()
        ctx.restoreGState()
    }

    private func drawPin(ctx: CGContext, center: CGPoint, colors: MapOverlayColors) {
        ctx.saveGState()
        ctx.setFillColor(UIColor.black.withAlphaComponent(0.25).cgColor)
        ctx.fillEllipse(in: CGRect(x: center.x - 10, y: center.y - 9, width: 20, height: 20))
        ctx.setFillColor(UIColor.white.cgColor)
        ctx.fillEllipse(in: CGRect(x: center.x - 9, y: center.y - 9, width: 18, height: 18))
        ctx.setFillColor(colors.pin.cgColor)
        ctx.fillEllipse(in: CGRect(x: center.x - 6, y: center.y - 6, width: 12, height: 12))
        ctx.restoreGState()
    }

    private func drawPinHandle(ctx: CGContext, center: CGPoint, colors: MapOverlayColors) {
        let grip = CGPoint(x: center.x, y: center.y + CGFloat(PinDragMath.shared.HANDLE_OFFSET_DP))
        let r: CGFloat = 14
        ctx.saveGState()
        ctx.setLineCap(.round)
        ctx.setStrokeColor(colors.halo.cgColor)
        ctx.setLineWidth(4)
        ctx.beginPath()
        ctx.move(to: center)
        ctx.addLine(to: grip)
        ctx.strokePath()

        ctx.setStrokeColor(colors.pin.cgColor)
        ctx.setLineWidth(2)
        ctx.beginPath()
        ctx.move(to: center)
        ctx.addLine(to: grip)
        ctx.strokePath()

        ctx.setFillColor(UIColor.black.withAlphaComponent(0.25).cgColor)
        ctx.fillEllipse(in: CGRect(x: grip.x - (r + 1), y: grip.y - r, width: (r + 1) * 2, height: (r + 1) * 2))
        ctx.setFillColor(UIColor.white.cgColor)
        ctx.fillEllipse(in: CGRect(x: grip.x - r, y: grip.y - r, width: r * 2, height: r * 2))
        ctx.setStrokeColor(colors.pin.cgColor)
        ctx.setLineWidth(2)
        ctx.strokeEllipse(in: CGRect(x: grip.x - r, y: grip.y - r, width: r * 2, height: r * 2))

        let a: CGFloat = 6
        let h: CGFloat = 2.5
        ctx.setFillColor(colors.pin.cgColor)
        for d in [CGPoint(x: 0, y: -1), CGPoint(x: 0, y: 1), CGPoint(x: -1, y: 0), CGPoint(x: 1, y: 0)] {
            let tip = CGPoint(x: grip.x + d.x * a, y: grip.y + d.y * a)
            let base = CGPoint(x: grip.x + d.x * (a - h), y: grip.y + d.y * (a - h))
            let side = CGPoint(x: -d.y * h, y: d.x * h)
            ctx.beginPath()
            ctx.move(to: tip)
            ctx.addLine(to: CGPoint(x: base.x + side.x, y: base.y + side.y))
            ctx.addLine(to: CGPoint(x: base.x - side.x, y: base.y - side.y))
            ctx.closePath()
            ctx.fillPath()
        }
        ctx.restoreGState()
    }

    private func drawPendingPin(ctx: CGContext, at: CGPoint, colors: MapOverlayColors) {
        ctx.saveGState()
        ctx.setFillColor(colors.halo.withAlphaComponent(0.6).cgColor)
        ctx.fillEllipse(in: CGRect(x: at.x - 14, y: at.y - 14, width: 28, height: 28))
        ctx.setStrokeColor(colors.pin.cgColor)
        ctx.setLineWidth(2)
        ctx.setLineDash(phase: 0, lengths: [5, 4])
        ctx.strokeEllipse(in: CGRect(x: at.x - 14, y: at.y - 14, width: 28, height: 28))
        ctx.setFillColor(colors.pin.cgColor)
        ctx.fillEllipse(in: CGRect(x: at.x - 3, y: at.y - 3, width: 6, height: 6))
        ctx.restoreGState()
    }

    private func haloShadow(_ color: UIColor) -> NSShadow {
        let s = NSShadow()
        s.shadowColor = color
        s.shadowOffset = .zero
        s.shadowBlurRadius = 4
        return s
    }

    private func drawLabel(
        _ text: String,
        at point: CGPoint,
        font: UIFont,
        color: UIColor,
        halo: NSShadow
    ) {
        let attrs: [NSAttributedString.Key: Any] = [
            .font: font,
            .foregroundColor: color,
            .shadow: halo,
        ]
        let ns = text as NSString
        let size = ns.size(withAttributes: attrs)
        ns.draw(
            at: CGPoint(x: point.x - size.width / 2, y: point.y - size.height / 2),
            withAttributes: attrs
        )
    }
}

/// Container UIView hosting an `MKMapView` plus a synchronized non-interactive `SunOverlayUIView`.
final class SunMapHostView: UIView {
    let mapView = MKMapView(frame: .zero)
    let overlayView = SunOverlayUIView(frame: .zero)
    var onLayoutReady: (() -> Void)?

    override init(frame: CGRect) {
        super.init(frame: frame)
        mapView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        overlayView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        addSubview(mapView)
        addSubview(overlayView)
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        mapView.frame = bounds
        overlayView.frame = bounds
        if bounds.width > 0 && bounds.height > 0 {
            onLayoutReady?()
        }
    }
}

/// Native `MKMapView` + synchronous `SunOverlayUIView` (`UIViewRepresentable` — never SwiftUI `Map`).
struct SunMapContainerView: UIViewRepresentable {
    let sun: SunState
    let day: DayOverlay
    let mapStyle: SunMapStyle
    let padding: UIEdgeInsets
    let visibleRect: CGRect
    let followCamera: Bool
    let pending: GeoPoint?
    let dragPoint: GeoPoint?
    let showHandle: Bool
    let handle: SunMapHandle

    let onReady: () -> Void
    let onCameraChanged: (_ bearing: Double, _ cameraTarget: GeoPoint?) -> Void
    let onOfflineChange: (Bool) -> Void
    let onLongPress: (GeoPoint) -> Void
    let onDragStart: () -> Void
    let onDragMove: (GeoPoint) -> Void
    let onDragEnd: (GeoPoint) -> Void
    let onDragCancel: () -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(parent: self)
    }

    func makeUIView(context: Context) -> SunMapHostView {
        let host = SunMapHostView(frame: .zero)
        let map = host.mapView
        let coord = context.coordinator
        coord.host = host
        handle.coordinator = coord

        map.delegate = coord
        map.isRotateEnabled = true
        map.isPitchEnabled = false
        map.showsCompass = false

        let longPress = UILongPressGestureRecognizer(target: coord, action: #selector(Coordinator.handleLongPress(_:)))
        map.addGestureRecognizer(longPress)

        let pinPan = UIPanGestureRecognizer(target: coord, action: #selector(Coordinator.handlePinPan(_:)))
        pinPan.maximumNumberOfTouches = 1
        pinPan.delegate = coord
        map.addGestureRecognizer(pinPan)

        host.onLayoutReady = { [weak coord] in
            coord?.handleLayoutReady()
        }

        coord.applyStyle(mapStyle, on: map)
        coord.applyPadding(padding, on: map)
        coord.syncOverlay()
        return host
    }

    func updateUIView(_ uiView: SunMapHostView, context: Context) {
        let coord = context.coordinator
        coord.parent = self
        handle.coordinator = coord

        let map = uiView.mapView
        if coord.lastAppliedStyle != mapStyle {
            coord.applyStyle(mapStyle, on: map)
        }
        coord.applyPadding(padding, on: map)
        coord.syncOverlay()
    }

    static func dismantleUIView(_ uiView: SunMapHostView, coordinator: Coordinator) {
        uiView.onLayoutReady = nil
        uiView.mapView.delegate = nil
        uiView.mapView.gestureRecognizers?.forEach { uiView.mapView.removeGestureRecognizer($0) }
        uiView.mapView.removeFromSuperview()
        uiView.overlayView.removeFromSuperview()
    }

    @MainActor
    final class Coordinator: NSObject, MKMapViewDelegate, UIGestureRecognizerDelegate {
        private static let worldPointsAtZoom0 = 256.0
        private static let worldMapPoints = 268_435_456.0

        var parent: SunMapContainerView
        weak var host: SunMapHostView?
        var lastAppliedStyle: SunMapStyle?

        private var readyNotified = false
        private var positioned = false
        private var offline = false
        private var lastBearing: Double = .nan
        private var grabOffset = PointF.Companion.shared.Zero

        init(parent: SunMapContainerView) {
            self.parent = parent
        }

        func handleLayoutReady() {
            if !readyNotified {
                readyNotified = true
                parent.onReady()
            }
            syncOverlay()
        }

        func applyStyle(_ style: SunMapStyle, on map: MKMapView) {
            lastAppliedStyle = style
            switch MapStyles.shared.resolve(style: style) {
            case .streets:
                let config = MKStandardMapConfiguration(elevationStyle: .flat)
                config.pointOfInterestFilter = .excludingAll
                map.preferredConfiguration = config
                map.overrideUserInterfaceStyle = .light
            case .dark:
                let config = MKStandardMapConfiguration(elevationStyle: .flat)
                config.pointOfInterestFilter = .excludingAll
                map.preferredConfiguration = config
                map.overrideUserInterfaceStyle = .dark
            case .satellite:
                let config = MKHybridMapConfiguration(elevationStyle: .flat)
                config.pointOfInterestFilter = .excludingAll
                map.preferredConfiguration = config
                map.overrideUserInterfaceStyle = .unspecified
            }
        }

        func applyPadding(_ insets: UIEdgeInsets, on map: MKMapView) {
            if map.layoutMargins != insets {
                map.layoutMargins = insets
            }
        }

        func syncOverlay() {
            guard let host else { return }
            let data = SunOverlayUIView.RenderData(
                sun: parent.sun,
                day: parent.day,
                mapStyle: parent.mapStyle,
                followCamera: parent.followCamera,
                pending: parent.pending,
                dragPoint: parent.dragPoint,
                showHandle: parent.showHandle,
                visibleRect: parent.visibleRect,
                offline: offline
            )
            host.overlayView.sync(mapView: host.mapView, data: data)
        }

        func cameraTarget() -> GeoPoint? {
            guard let map = host?.mapView else { return nil }
            let bounds = map.bounds
            guard bounds.width > 0 && bounds.height > 0 else { return nil }
            let pad = parent.padding
            let cx = pad.left + (bounds.width - pad.left - pad.right) / 2
            let cy = pad.top + (bounds.height - pad.top - pad.bottom) / 2
            let coord = map.convert(CGPoint(x: cx, y: cy), toCoordinateFrom: map)
            guard coord.latitude.isFinite && coord.longitude.isFinite else { return nil }
            return GeoPoint(
                latitude: min(max(coord.latitude, -90.0), 90.0),
                longitude: min(max(coord.longitude, -180.0), 180.0)
            )
        }

        func focus(point: GeoPoint, zoom: Double, animated: Bool) {
            guard let map = host?.mapView else { return }
            let width = Double(map.bounds.width)
            let height = Double(map.bounds.height)
            guard width > 0 && height > 0 else { return }

            let heading = map.camera.heading
            let mapPointsPerPoint = Self.worldMapPoints / (Self.worldPointsAtZoom0 * pow(2.0, zoom))
            let pad = parent.padding
            let dx = Double(pad.left - pad.right) / 2.0
            let dy = Double(pad.top - pad.bottom) / 2.0
            let h = heading * .pi / 180.0

            let target = MKMapPoint(CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude))
            let centerPoint = MKMapPoint(
                x: target.x + (dy * sin(h) - dx * cos(h)) * mapPointsPerPoint,
                y: target.y - (dy * cos(h) + dx * sin(h)) * mapPointsPerPoint
            )
            let centerCoord = centerPoint.coordinate

            let wantedMetersPerPoint = mapPointsPerPoint * MKMetersPerMapPointAtLatitude(point.latitude)
            let currentMpp = metersPerPoint(map: map, width: width, height: height)
            let distance: Double
            if currentMpp > 0 && map.camera.centerCoordinateDistance > 0 {
                distance = map.camera.centerCoordinateDistance * wantedMetersPerPoint / currentMpp
            } else {
                distance = wantedMetersPerPoint * height / (2.0 * tan(15.0 * .pi / 180.0))
            }

            let camera = MKMapCamera(
                lookingAtCenter: centerCoord,
                fromDistance: max(distance, 20.0),
                pitch: 0.0,
                heading: heading
            )
            map.setCamera(camera, animated: positioned && animated)
            positioned = true
        }

        private func metersPerPoint(map: MKMapView, width: Double, height: Double) -> Double {
            let span = width / 4.0
            let a = map.convert(CGPoint(x: width / 2.0 - span, y: height / 2.0), toCoordinateFrom: map)
            let b = map.convert(CGPoint(x: width / 2.0 + span, y: height / 2.0), toCoordinateFrom: map)
            let meters = MKMapPoint(a).distance(to: MKMapPoint(b))
            return meters.isFinite ? meters / (2.0 * span) : 0.0
        }

        func resetNorth() {
            guard let map = host?.mapView,
                  let camera = map.camera.copy() as? MKMapCamera else { return }
            camera.heading = 0.0
            map.setCamera(camera, animated: true)
        }

        func retryStyle() {
            guard let map = host?.mapView else { return }
            offline = false
            parent.onOfflineChange(false)
            applyStyle(parent.mapStyle, on: map)
        }

        // MARK: MKMapViewDelegate

        func mapViewDidChangeVisibleRegion(_ mapView: MKMapView) {
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            syncOverlay()
            CATransaction.commit()

            let bearing = mapView.camera.heading
            let target = parent.followCamera ? cameraTarget() : nil
            if parent.followCamera || lastBearing.isNaN || abs(bearing - lastBearing) >= 0.25 {
                lastBearing = bearing
                parent.onCameraChanged(bearing, target)
            }
        }

        func mapView(_ mapView: MKMapView, regionDidChangeAnimated animated: Bool) {
            syncOverlay()
            let bearing = mapView.camera.heading
            lastBearing = bearing
            parent.onCameraChanged(bearing, parent.followCamera ? cameraTarget() : nil)
        }

        func mapViewDidFinishLoadingMap(_ mapView: MKMapView) {
            if offline {
                offline = false
                parent.onOfflineChange(false)
            }
        }

        func mapViewDidFailLoadingMap(_ mapView: MKMapView, withError error: Error) {
            if !offline {
                offline = true
                parent.onOfflineChange(true)
            }
        }

        // MARK: Gestures (Long Press & 32pt Pin/Handle Pan)

        @objc func handleLongPress(_ recognizer: UILongPressGestureRecognizer) {
            guard recognizer.state == .began,
                  let map = host?.mapView else { return }
            let pt = recognizer.location(in: map)
            let coord = map.convert(pt, toCoordinateFrom: map)
            guard coord.latitude.isFinite && coord.longitude.isFinite else { return }
            parent.onLongPress(
                GeoPoint(
                    latitude: min(max(coord.latitude, -90.0), 90.0),
                    longitude: min(max(coord.longitude, -180.0), 180.0)
                )
            )
        }

        func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
            guard !parent.followCamera,
                  parent.showHandle,
                  let overlay = host?.overlayView else { return false }
            let touch = gestureRecognizer.location(in: overlay).pointF
            let radius = PinDragMath.shared.GRAB_RADIUS_DP
            let pinPF = overlay.currentPinScreen?.pointF
            let handlePF = overlay.currentHandleScreen?.pointF
            return PinDragMath.shared.isOnPin(touch: touch, target: pinPF, radiusPx: radius)
                || PinDragMath.shared.isOnPin(touch: touch, target: handlePF, radiusPx: radius)
        }

        @objc func handlePinPan(_ recognizer: UIPanGestureRecognizer) {
            guard let host else { return }
            let overlay = host.overlayView
            let map = host.mapView
            let touchCG = recognizer.location(in: overlay)
            let touch = touchCG.pointF

            switch recognizer.state {
            case .began:
                let pinPF = overlay.currentPinScreen?.pointF ?? touch
                let liftPx: Float = PinDragMath.shared.isOnPin(
                    touch: touch,
                    target: overlay.currentPinScreen?.pointF,
                    radiusPx: PinDragMath.shared.GRAB_RADIUS_DP
                ) ? 28 : 0
                grabOffset = PinDragMath.shared.grabOffset(touch: touch, pin: pinPF, liftPx: liftPx)
                parent.onDragStart()
                let shifted = touch.minus(other: grabOffset)
                let coord = map.convert(shifted.cgPoint, toCoordinateFrom: overlay)
                if coord.latitude.isFinite && coord.longitude.isFinite {
                    parent.onDragMove(GeoPoint(
                        latitude: min(max(coord.latitude, -90.0), 90.0),
                        longitude: min(max(coord.longitude, -180.0), 180.0)
                    ))
                }
            case .changed:
                let shifted = touch.minus(other: grabOffset)
                let coord = map.convert(shifted.cgPoint, toCoordinateFrom: overlay)
                if coord.latitude.isFinite && coord.longitude.isFinite {
                    parent.onDragMove(GeoPoint(
                        latitude: min(max(coord.latitude, -90.0), 90.0),
                        longitude: min(max(coord.longitude, -180.0), 180.0)
                    ))
                }
            case .ended:
                let shifted = touch.minus(other: grabOffset)
                let coord = map.convert(shifted.cgPoint, toCoordinateFrom: overlay)
                if coord.latitude.isFinite && coord.longitude.isFinite {
                    parent.onDragEnd(GeoPoint(
                        latitude: min(max(coord.latitude, -90.0), 90.0),
                        longitude: min(max(coord.longitude, -180.0), 180.0)
                    ))
                } else {
                    parent.onDragCancel()
                }
            default:
                parent.onDragCancel()
            }
        }
    }
}

// MARK: - Map Tab Screen

struct MapTabView: View {
    let ui: SunUiState
    let controller: SunController
    let onOpenSearch: () -> Void
    let onRequestLocation: () -> Void

    @StateObject private var mapHandle = SunMapHandle()
    @State private var mapReady = false
    @State private var bearing: Double = 0.0
    @State private var cameraTarget: GeoPoint?
    @State private var offline = false
    @State private var shadowOpen = false
    @State private var movingPin = false
    @State private var pendingPin: GeoPoint?
    @State private var dragPoint: GeoPoint?
    @State private var lastFocusKey: String?
    @State private var bottomCardHeight: CGFloat = 240
    @State private var showLocationDeniedAlert = false

    @Environment(\.windowWidthClass) private var widthClass
    @Environment(\.plainReduceMotion) private var reduceMotion
    @Environment(\.openURL) private var openURL

    var body: some View {
        let state = ui.sun
        let activeStyle = MapStyles.shared.resolve(style: ui.mapStyle)
        let activePlace = state.place
        let focusKey = "\(activePlace.point.latitude),\(activePlace.point.longitude)-\(state.poleHeightMeters)"
        let overlayDay = DayOverlay.companion.of(state: state)

        GeometryReader { geo in
            let safeTop = geo.safeAreaInsets.top
            let safeBottom = geo.safeAreaInsets.bottom
            let safeLeft = geo.safeAreaInsets.leading
            let safeRight = geo.safeAreaInsets.trailing
            let isLandscape = geo.size.width > geo.size.height
            let useSidePanel = isLandscape && widthClass != .compact

            let topPad = safeTop + 68
            let bottomPad = useSidePanel ? (safeBottom + 24) : (bottomCardHeight + safeBottom + 28)
            let rightPad = useSidePanel ? min(geo.size.width * 0.42, 420) + 16 : (safeRight + 16)
            let leftPad = safeLeft + 16

            let visibleRect = CGRect(
                x: leftPad,
                y: topPad,
                width: max(geo.size.width - leftPad - rightPad, 64),
                height: max(geo.size.height - topPad - bottomPad, 64)
            )
            let insets = UIEdgeInsets(top: topPad, left: leftPad, bottom: bottomPad, right: rightPad)

            ZStack {
                SunMapContainerView(
                    sun: state,
                    day: overlayDay,
                    mapStyle: activeStyle,
                    padding: insets,
                    visibleRect: visibleRect,
                    followCamera: movingPin,
                    pending: pendingPin,
                    dragPoint: dragPoint,
                    showHandle: !movingPin && pendingPin == nil,
                    handle: mapHandle,
                    onReady: {
                        mapReady = true
                        let z = DayOverlay.companion.fitLength(state: state)
                        let zoom = MapGeometry.shared.zoomForLength(meters: z, targetDp: 150, latitude: state.latitude)
                        mapHandle.focus(point: state.place.point, zoom: zoom, animated: false)
                        lastFocusKey = focusKey
                    },
                    onCameraChanged: { newBearing, target in
                        bearing = newBearing
                        cameraTarget = target
                    },
                    onOfflineChange: { offline = $0 },
                    onLongPress: { point in
                        guard !movingPin else { return }
                        pendingPin = point
                    },
                    onDragStart: {},
                    onDragMove: { dragPoint = $0 },
                    onDragEnd: { point in
                        dragPoint = nil
                        commitPinPoint(point)
                    },
                    onDragCancel: { dragPoint = nil }
                )
                .ignoresSafeArea()
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(SunStrings.localized("map_description"))
                .accessibilityValue(SunStrings.overlaySummary(state: state, day: overlayDay))

                if movingPin {
                    MovePinCrosshairView(
                        center: CGPoint(x: visibleRect.midX, y: visibleRect.midY)
                    )
                    .allowsHitTesting(false)
                }

                // Floating chrome
                VStack(spacing: 0) {
                    topBar(state: state, activeStyle: activeStyle)
                        .padding(.horizontal, 16)
                        .padding(.top, 8)

                    if offline {
                        offlinePill
                            .padding(.top, 8)
                    }

                    Spacer()

                    if useSidePanel {
                        HStack(alignment: .bottom, spacing: 12) {
                            VStack(alignment: .leading, spacing: 10) {
                                if let confirmPoint = activeConfirmPoint(cameraTarget: cameraTarget) {
                                    pinConfirmBar(point: confirmPoint)
                                }
                                mapActionButtons(state: state)
                            }
                            Spacer()
                            bottomCardStack(state: state)
                                .frame(width: min(geo.size.width * 0.4, 390))
                        }
                        .padding(.horizontal, 16)
                        .padding(.bottom, 12)
                    } else {
                        VStack(spacing: 10) {
                            HStack(alignment: .bottom) {
                                Spacer()
                                mapActionButtons(state: state)
                            }

                            if let confirmPoint = activeConfirmPoint(cameraTarget: cameraTarget) {
                                pinConfirmBar(point: confirmPoint)
                            }

                            bottomCardStack(state: state)
                        }
                        .padding(.horizontal, 14)
                        .padding(.bottom, 10)
                    }
                }
            }
            .onChange(of: focusKey) { _, newKey in
                guard mapReady && newKey != lastFocusKey && !movingPin else { return }
                lastFocusKey = newKey
                let z = DayOverlay.companion.fitLength(state: state)
                let zoom = MapGeometry.shared.zoomForLength(meters: z, targetDp: 150, latitude: state.latitude)
                mapHandle.focus(point: state.place.point, zoom: zoom, animated: true)
            }
            .alert(SunStrings.localized("place_location_permission_missing"), isPresented: $showLocationDeniedAlert) {
                Button(SunStrings.localized("ar_camera_open_settings")) {
                    if let url = URL(string: UIApplication.openSettingsURLString) {
                        openURL(url)
                    }
                }
                Button(SunStrings.localized("app_cancel"), role: .cancel) {}
            } message: {
                Text(SunStrings.localized("app_location_disabled"))
            }
        }
    }

    private func activeConfirmPoint(cameraTarget: GeoPoint?) -> GeoPoint? {
        if let pending = pendingPin { return pending }
        if movingPin { return cameraTarget ?? mapHandle.currentCameraTarget() }
        return nil
    }

    private func topBar(state: SunState, activeStyle: SunMapStyle) -> some View {
        HStack(spacing: 8) {
            LocationChipView(place: state.place, onTap: onOpenSearch)

            Spacer(minLength: 4)

            Button {
                pendingPin = nil
                if reduceMotion {
                    movingPin.toggle()
                } else {
                    withAnimation(.easeInOut(duration: 0.2)) {
                        movingPin.toggle()
                    }
                }
            } label: {
                Label(
                    SunStrings.localized(movingPin ? "map_stop_moving_pin" : "map_move_pin"),
                    systemImage: movingPin ? "xmark" : "mappin.and.ellipse"
                )
                .labelStyle(.iconOnly)
                .font(.system(size: 16, weight: .semibold))
                .frame(width: 44, height: 44)
                .plainGlassPill(
                    interactive: true,
                    tint: movingPin ? SunThemeColors.amber.opacity(0.35) : nil
                )
            }
            .buttonStyle(.plain)
            .accessibilityLabel(SunStrings.localized(movingPin ? "map_stop_moving_pin" : "map_move_pin"))

            Menu {
                ForEach(MapStyles.shared.available, id: \.self) { style in
                    Button {
                        controller.dispatch(action: SunUiActionSetMapStyle(style: style))
                    } label: {
                        if style == activeStyle {
                            Label(SunStrings.mapStyleName(style), systemImage: "checkmark")
                        } else {
                            Text(SunStrings.mapStyleName(style))
                        }
                    }
                }
            } label: {
                Image(systemName: "map")
                    .font(.system(size: 16, weight: .semibold))
                    .frame(width: 44, height: 44)
                    .plainGlassPill(interactive: true)
            }
            .accessibilityLabel(SunStrings.formatted("map_style_button_description", SunStrings.mapStyleName(activeStyle)))
        }
        .readableWidth()
    }

    private var offlinePill: some View {
        HStack(spacing: 8) {
            Image(systemName: "wifi.slash")
                .font(.caption.weight(.semibold))
            Text(SunStrings.localized("map_offline"))
                .font(.caption.weight(.medium))
            Button(SunStrings.localized("map_retry")) {
                mapHandle.retryStyle()
            }
            .font(.caption.weight(.bold))
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 6)
        .plainGlassPill(interactive: true)
    }

    private func mapActionButtons(state: SunState) -> some View {
        VStack(spacing: 10) {
            if abs(bearing) >= 2.0 {
                Button {
                    mapHandle.resetNorth()
                } label: {
                    Image(systemName: "location.north.fill")
                        .font(.system(size: 16, weight: .semibold))
                        .rotationEffect(.degrees(-bearing))
                        .frame(width: 44, height: 44)
                        .plainGlassPill(interactive: true)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(SunStrings.localized("map_north_up"))
            }

            Button {
                let z = DayOverlay.companion.fitLength(state: state)
                let zoom = MapGeometry.shared.zoomForLength(meters: z, targetDp: 150, latitude: state.latitude)
                mapHandle.focus(point: state.place.point, zoom: zoom, animated: !reduceMotion)
            } label: {
                Image(systemName: "scope")
                    .font(.system(size: 16, weight: .semibold))
                    .frame(width: 44, height: 44)
                    .plainGlassPill(interactive: true)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(SunStrings.localized("map_show_pin"))

            Button {
                let status = CLLocationManager().authorizationStatus
                if status == .denied || status == .restricted {
                    showLocationDeniedAlert = true
                } else {
                    onRequestLocation()
                }
            } label: {
                Image(systemName: "location.fill")
                    .font(.system(size: 16, weight: .semibold))
                    .frame(width: 44, height: 44)
                    .plainGlassPill(interactive: true)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(SunStrings.localized("map_use_my_location"))
        }
    }

    private func pinConfirmBar(point: GeoPoint) -> some View {
        HStack(spacing: 10) {
            Text(movingPin ? SunStrings.localized("map_pin_pan_hint") : SunStrings.localized("map_pin_confirm_question"))
                .font(.subheadline.weight(.medium))
                .lineLimit(1)
            Spacer()
            Button(SunStrings.localized("map_pin_cancel")) {
                pendingPin = nil
                movingPin = false
            }
            .font(.subheadline)
            Button(SunStrings.localized("map_pin_set_here")) {
                pendingPin = nil
                movingPin = false
                commitPinPoint(point)
            }
            .font(.subheadline.weight(.semibold))
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .plainGlassSurface(cornerRadius: 18, interactive: true)
        .readableWidth()
    }

    private func bottomCardStack(state: SunState) -> some View {
        VStack(spacing: 8) {
            if shadowOpen {
                ShadowPanelView(
                    state: state,
                    onPoleHeightChange: { controller.dispatch(action: SunUiActionSetPoleHeight(meters: $0)) },
                    onUnitChange: { controller.dispatch(action: SunUiActionSetUnit(unit: $0)) }
                )
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }

            MapBottomCardView(
                state: state,
                shadowOpen: shadowOpen,
                onToggleShadow: {
                    if reduceMotion {
                        shadowOpen.toggle()
                    } else {
                        withAnimation(.spring(response: 0.3, dampingFraction: 0.85)) {
                            shadowOpen.toggle()
                        }
                    }
                },
                onScrub: { controller.dispatch(action: SunUiActionScrubTo(epochMillis: $0)) },
                onSelectDate: { controller.dispatch(action: SunUiActionSelectDate(date: $0)) },
                onNow: { controller.dispatch(action: SunUiActionBackToNow()) }
            )
        }
        .background {
            GeometryReader { proxy in
                Color.clear
                    .onAppear { bottomCardHeight = proxy.size.height }
                    .onChange(of: proxy.size.height) { _, h in bottomCardHeight = h }
            }
        }
        .readableWidth()
    }

    private func commitPinPoint(_ point: GeoPoint) {
        let clamped = GeoPoint(
            latitude: min(max(point.latitude, -85.0), 85.0),
            longitude: min(max(point.longitude, -180.0), 180.0)
        )
        Task {
            do {
                let resolved = try await controller.placeAt(point: clamped)
                await MainActor.run {
                    controller.dispatch(action: SunUiActionSelectPlace(place: resolved, source: .map))
                }
            } catch {
                let zone = await MainActor.run { TimeZone.current.identifier }
                let fallback = Place(
                    name: SunStrings.localized("place_dropped_pin"),
                    detail: Format.shared.coordinates(latitude: clamped.latitude, longitude: clamped.longitude),
                    point: clamped,
                    zoneId: zone
                )
                await MainActor.run {
                    controller.dispatch(action: SunUiActionSelectPlace(place: fallback, source: .map))
                }
            }
        }
    }
}

private struct MovePinCrosshairView: View {
    let center: CGPoint

    var body: some View {
        ZStack {
            Circle()
                .strokeBorder(SunThemeColors.amber, lineWidth: 2)
                .frame(width: 28, height: 28)
            Circle()
                .fill(SunThemeColors.amber)
                .frame(width: 6, height: 6)
        }
        .position(center)
    }
}

// MARK: - Bottom Card & Shadow Panel

struct MapBottomCardView: View {
    let state: SunState
    let shadowOpen: Bool
    let onToggleShadow: () -> Void
    let onScrub: (Int64) -> Void
    let onSelectDate: (LocalDate) -> Void
    let onNow: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            VStack(alignment: .leading, spacing: 4) {
                HStack(alignment: .center, spacing: 8) {
                    Text(state.timeText())
                        .font(.title3.weight(.semibold).monospacedDigit())
                        .lineLimit(1)
                        .layoutPriority(1)

                    Spacer(minLength: 6)

                    Button(action: onToggleShadow) {
                        HStack(spacing: 6) {
                            Image(systemName: "figure.stand")
                                .font(.caption.weight(.semibold))
                            Text(shadowButtonLabel)
                                .font(.caption.weight(.semibold).monospacedDigit())
                                .lineLimit(1)
                                .minimumScaleFactor(0.85)
                            Image(systemName: shadowOpen ? "chevron.down" : "chevron.up")
                                .font(.caption2.weight(.semibold))
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 7)
                        .background(
                            Capsule().fill(Color.primary.opacity(shadowOpen ? 0.14 : 0.08))
                        )
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(SunStrings.localized(shadowOpen ? "map_hide_shadow_details" : "map_show_shadow_details"))
                }

                Text(SunStrings.formatted(
                    "map_sun_position",
                    Format.shared.degrees(value: state.sun.altitude, decimals: 0),
                    Format.shared.degrees(value: state.sun.azimuth, decimals: 0),
                    Format.shared.compass(azimuth: state.sun.azimuth)
                ))
                .font(.caption)
                .foregroundStyle(.secondary)
                .lineLimit(2)
                .fixedSize(horizontal: false, vertical: true)
            }

            TimeRibbonView(
                state: state,
                contentColor: .primary,
                onScrub: onScrub
            )

            DateBarView(
                date: state.date,
                showNow: !state.followNow,
                contentColor: .primary,
                place: state.place,
                selectedMinute: {
                    let l = SunCalendar.shared.localDateTime(epochMillis: state.epochMillis, zoneId: state.zoneId)
                    return Float(l.hour * 60 + l.minute)
                }(),
                onSelectDate: onSelectDate,
                onNow: onNow
            )
        }
        .padding(14)
        .plainGlassSurface(cornerRadius: 24)
    }

    private var shadowButtonLabel: String {
        if let shadow = state.shadow {
            return SunStrings.formatted(
                "map_shadow_short",
                Format.shared.length(meters: shadow.length, unit: state.unit),
                Format.shared.compass(azimuth: shadow.azimuth)
            )
        }
        return SunStrings.localized("map_no_shadow")
    }
}

struct ShadowPanelView: View {
    let state: SunState
    let onPoleHeightChange: (Double) -> Void
    let onUnitChange: (LengthUnit) -> Void

    @Environment(\.colorScheme) private var colorScheme
    @State private var heightText: String
    @State private var heightError: String?
    @FocusState private var fieldFocused: Bool

    init(
        state: SunState,
        onPoleHeightChange: @escaping (Double) -> Void,
        onUnitChange: @escaping (LengthUnit) -> Void
    ) {
        self.state = state
        self.onPoleHeightChange = onPoleHeightChange
        self.onUnitChange = onUnitChange
        let initial = PoleHeight.shared.format(meters: state.poleHeightMeters, unit: state.unit)
        self._heightText = State(initialValue: initial)
    }

    var body: some View {
        let shadow = state.shadow
        let isMetric = state.unit == .meters
        let primaryText = colorScheme == .dark ? SunThemeColors.panelContent : SunThemeColors.dayInk
        let mutedText = primaryText.opacity(0.72)
        let subtleFill = colorScheme == .dark ? Color.white.opacity(0.08) : Color.black.opacity(0.06)

        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text(SunStrings.localized("map_shadow_title"))
                    .font(.headline)

                Spacer()

                Picker(
                    SunStrings.localized("map_pole_height"),
                    selection: Binding(
                        get: { state.unit },
                        set: { newUnit in
                            onUnitChange(newUnit)
                            heightText = PoleHeight.shared.format(meters: state.poleHeightMeters, unit: newUnit)
                            heightError = nil
                        }
                    )
                ) {
                    Text("m").tag(LengthUnit.meters)
                    Text("ft").tag(LengthUnit.feet)
                }
                .pickerStyle(.segmented)
                .frame(width: 110)
            }

            HStack(spacing: 14) {
                ElevationDiagramView(altitude: state.sun.altitude)
                    .frame(width: 108, height: 64)
                    .background(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .fill(subtleFill)
                    )

                VStack(alignment: .leading, spacing: 2) {
                    if let shadow {
                        Text(Format.shared.length(meters: shadow.length, unit: state.unit))
                            .font(.title2.weight(.semibold).monospacedDigit())
                        Text(SunStrings.formatted(
                            "map_shadow_toward",
                            Format.shared.degrees(value: shadow.azimuth, decimals: 0),
                            Format.shared.compass(azimuth: shadow.azimuth)
                        ))
                        .font(.caption)
                        .foregroundStyle(mutedText)
                        let ratio = shadow.length / max(state.poleHeightMeters, 0.01)
                        Text(SunStrings.formatted("map_shadow_ratio", Format.shared.fixed(value: ratio, decimals: 2)))
                            .font(.caption)
                            .foregroundStyle(mutedText)
                    } else {
                        Text(SunStrings.localized("map_sun_below_horizon"))
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(mutedText)
                    }
                }
            }

            HStack(spacing: 10) {
                Text(SunStrings.localized("map_pole_height"))
                    .font(.subheadline.weight(.medium))
                Spacer()
                TextField(
                    "",
                    text: $heightText
                )
                .keyboardType(.decimalPad)
                .multilineTextAlignment(.trailing)
                .focused($fieldFocused)
                .frame(width: 78)
                .padding(.horizontal, 10)
                .padding(.vertical, 6)
                .background(
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                        .fill(subtleFill)
                )
                .onChange(of: heightText) { _, newValue in
                    let parsed = PoleHeight.shared.parse(text: newValue, unit: state.unit)
                    switch onEnum(of: parsed) {
                    case .valid(let v):
                        heightError = nil
                        if !PoleHeight.shared.isSame(a: v.meters, b: state.poleHeightMeters) {
                            onPoleHeightChange(v.meters)
                        }
                    case .empty:
                        heightError = SunStrings.localized("map_pole_height_empty")
                    case .notANumber:
                        heightError = SunStrings.localized("map_pole_height_not_a_number")
                    case .outOfRange:
                        heightError = SunStrings.formatted(
                            "map_pole_height_out_of_range",
                            PoleHeight.shared.rangeText(unit: state.unit)
                        )
                    }
                }
                .accessibilityLabel(SunStrings.localized(isMetric ? "map_pole_height_in_metres" : "map_pole_height_in_feet"))

                Text(SunStrings.localized(isMetric ? "map_unit_metres" : "map_unit_feet"))
                    .font(.subheadline)
                    .foregroundStyle(mutedText)
            }

            if let heightError {
                Text(heightError)
                    .font(.caption)
                    .foregroundStyle(.red)
            }

            Slider(
                value: Binding(
                    get: { Double(PoleHeight.shared.toSlider(meters: state.poleHeightMeters)) },
                    set: { fraction in
                        let meters = PoleHeight.shared.fromSlider(fraction: Float(fraction), unit: state.unit)
                        onPoleHeightChange(meters)
                        if !fieldFocused {
                            heightText = PoleHeight.shared.format(meters: meters, unit: state.unit)
                        }
                        heightError = nil
                    }
                ),
                in: 0...1
            )
            .tint(SunThemeColors.amber)

            FlowLayout(spacing: 8) {
                ForEach(PoleHeight.shared.presets(unit: state.unit), id: \.meters) { preset in
                    let selected = PoleHeight.shared.isSame(a: preset.meters, b: state.poleHeightMeters)
                    Button {
                        fieldFocused = false
                        onPoleHeightChange(preset.meters)
                        heightText = PoleHeight.shared.format(meters: preset.meters, unit: state.unit)
                        heightError = nil
                    } label: {
                        let labelText: String = preset.person
                            ? SunStrings.formatted("map_pole_preset_person", preset.label)
                            : preset.label
                        Text(labelText)
                            .font(.caption.weight(selected ? .semibold : .regular).monospacedDigit())
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(
                                Capsule().fill(
                                    selected ? SunThemeColors.amber.opacity(0.28) : subtleFill
                                )
                            )
                            .frame(minHeight: 36)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .foregroundStyle(primaryText)
        .padding(14)
        .plainGlassSurface(
            cornerRadius: 22,
            fallbackFill: colorScheme == .dark ? SunThemeColors.inkSurface : Color(.secondarySystemBackground)
        )
        .onChange(of: state.poleHeightMeters) { _, newMeters in
            if !fieldFocused {
                heightText = PoleHeight.shared.format(meters: newMeters, unit: state.unit)
            }
        }
    }
}

struct ElevationDiagramView: View {
    let altitude: Double

    var body: some View {
        Canvas { context, size in
            let layout = MapGeometry.shared.sideElevation(
                altitude: altitude,
                width: Float(size.width),
                height: Float(size.height)
            )
            let groundY = CGFloat(layout?.groundY ?? Float(size.height * 0.92))
            let poleX = CGFloat(layout?.poleBase.x ?? Float(size.width * 0.34))

            var ground = Path()
            ground.move(to: CGPoint(x: 6, y: groundY))
            ground.addLine(to: CGPoint(x: size.width - 6, y: groundY))
            context.stroke(ground, with: .color(.secondary.opacity(0.45)), lineWidth: 1.5)

            guard let layout else {
                var pole = Path()
                pole.move(to: CGPoint(x: poleX, y: groundY))
                pole.addLine(to: CGPoint(x: poleX, y: groundY - size.height * 0.55))
                context.stroke(pole, with: .color(.primary), style: StrokeStyle(lineWidth: 2.5, lineCap: .round))
                return
            }

            let poleBase = layout.poleBase.cgPoint
            let poleTop = layout.poleTop.cgPoint
            let sunPt = layout.sun.cgPoint
            let shadowEnd = CGPoint(x: CGFloat(layout.shadowTipX), y: groundY)

            var shadowLine = Path()
            shadowLine.move(to: poleBase)
            shadowLine.addLine(to: shadowEnd)
            if layout.clipped {
                context.stroke(
                    shadowLine,
                    with: .linearGradient(
                        Gradient(colors: [PhasePalette.blue, PhasePalette.blue.opacity(0)]),
                        startPoint: poleBase,
                        endPoint: shadowEnd
                    ),
                    style: StrokeStyle(lineWidth: 3.5, lineCap: .round)
                )
            } else {
                context.stroke(
                    shadowLine,
                    with: .color(PhasePalette.blue),
                    style: StrokeStyle(lineWidth: 3.5, lineCap: .round)
                )
            }

            var ray = Path()
            ray.move(to: sunPt)
            ray.addLine(to: layout.rayEnd.cgPoint)
            context.stroke(
                ray,
                with: .color(SunThemeColors.amber),
                style: StrokeStyle(lineWidth: 1.5, dash: [4, 3])
            )

            var pole = Path()
            pole.move(to: poleBase)
            pole.addLine(to: poleTop)
            context.stroke(pole, with: .color(.primary), style: StrokeStyle(lineWidth: 2.5, lineCap: .round))

            context.fill(
                Path(ellipseIn: CGRect(x: sunPt.x - 5, y: sunPt.y - 5, width: 10, height: 10)),
                with: .color(PhasePalette.sun)
            )
        }
        .accessibilityHidden(true)
    }
}
