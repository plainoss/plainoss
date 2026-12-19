import CoreLocation
import MapKit
import Observation
import SunTrackerCore
import SwiftUI
import UIKit

@Observable
@MainActor
final class MapKitController {
    weak var mapView: SunMKMapView? {
        didSet {
            if mapView == nil {
                isReady = false
                positioned = false
                paddingTop = 0
                paddingBottom = 0
            }
        }
    }

    private(set) var isReady: Bool = false
    private(set) var cameraVersion: Int = 0
    private(set) var bearing: Double = 0.0
    var offline: Bool = false

    private var positioned = false
    private var paddingTop: CGFloat = 0
    private var paddingBottom: CGFloat = 0

    private static let worldPointsAtZoom0 = 256.0
    private static let worldMapPoints = 268_435_456.0

    func onLayout() {
        guard let map = mapView else { return }
        if !isReady && map.bounds.width > 0 && map.bounds.height > 0 {
            isReady = true
        }
    }

    func onCameraChanged() {
        if let map = mapView {
            bearing = map.camera.heading
        }
        cameraVersion &+= 1
    }

    func toScreen(_ point: GeoPoint) -> CGPoint? {
        _ = cameraVersion
        guard let map = mapView, map.bounds.width > 0, map.bounds.height > 0 else { return nil }
        return map.convert(CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude), toPointTo: map)
    }

    func fromScreen(_ pt: CGPoint) -> GeoPoint? {
        guard let map = mapView else { return nil }
        let coord = map.convert(pt, toCoordinateFrom: map)
        guard coord.latitude.isFinite, coord.longitude.isFinite else { return nil }
        return GeoPoint(
            latitude: clampDouble(coord.latitude, -90.0, 90.0),
            longitude: clampDouble(coord.longitude, -180.0, 180.0)
        )
    }

    func cameraTarget() -> GeoPoint? {
        _ = cameraVersion
        guard let map = mapView else { return nil }
        let w = map.bounds.width
        let h = map.bounds.height
        guard w > 0, h > 0 else { return nil }
        let centerPt = CGPoint(x: w / 2.0, y: paddingTop + (h - paddingTop - paddingBottom) / 2.0)
        return fromScreen(centerPt)
    }

    func focus(point: GeoPoint, zoom: Double, topPadding: CGFloat, bottomPadding: CGFloat) {
        guard let map = mapView else { return }
        setPadding(top: topPadding, bottom: bottomPadding)
        let w = Double(map.bounds.width)
        let h = Double(map.bounds.height)
        guard w > 0, h > 0 else { return }
        let heading = map.camera.heading
        let mapPointsPerPoint = Self.worldMapPoints / (Self.worldPointsAtZoom0 * pow(2.0, zoom))

        let dy = Double(paddingTop - paddingBottom) / 2.0
        let hRad = heading * sunRad
        let target = MKMapPoint(CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude))
        let shifted = MKMapPoint(
            x: target.x + dy * mapPointsPerPoint * sin(hRad),
            y: target.y - dy * mapPointsPerPoint * cos(hRad)
        )
        let centerCoord = shifted.coordinate

        let wantedMetersPerPoint = mapPointsPerPoint * MKMetersPerMapPointAtLatitude(point.latitude)
        let currentMetersPerPoint = metersPerPoint(map: map, width: w, height: h)
        let distance: CLLocationDistance
        if currentMetersPerPoint > 0 && map.camera.centerCoordinateDistance > 0 {
            distance = map.camera.centerCoordinateDistance * wantedMetersPerPoint / currentMetersPerPoint
        } else {
            distance = wantedMetersPerPoint * h / (2.0 * tan(15.0 * sunRad))
        }
        let camera = MKMapCamera(lookingAtCenter: centerCoord, fromDistance: distance, pitch: 0.0, heading: heading)
        map.setCamera(camera, animated: positioned)
        positioned = true
    }

    private func metersPerPoint(map: MKMapView, width: Double, height: Double) -> Double {
        let span = width / 4.0
        let a = map.convert(CGPoint(x: width / 2.0 - span, y: height / 2.0), toCoordinateFrom: map)
        let b = map.convert(CGPoint(x: width / 2.0 + span, y: height / 2.0), toCoordinateFrom: map)
        let meters = MKMapPoint(a).distance(to: MKMapPoint(b))
        return meters.isFinite ? meters / (2.0 * span) : 0.0
    }

    func setPadding(top: CGFloat, bottom: CGFloat) {
        guard let map = mapView else { return }
        if abs(top - paddingTop) < 0.5 && abs(bottom - paddingBottom) < 0.5 { return }
        paddingTop = top
        paddingBottom = bottom
        map.layoutMargins = UIEdgeInsets(top: top, left: 0, bottom: bottom, right: 0)
    }

    func resetNorth() {
        guard let map = mapView else { return }
        let camera = MKMapCamera(
            lookingAtCenter: map.camera.centerCoordinate,
            fromDistance: map.camera.centerCoordinateDistance,
            pitch: 0.0,
            heading: 0.0
        )
        map.setCamera(camera, animated: true)
    }

    func retryStyle() {
        guard let map = mapView, let style = map.currentStyle else { return }
        offline = false
        applyStyle(style)
    }

    func applyStyle(_ style: SunTrackerCore.MapStyle) {
        guard let map = mapView else { return }
        map.currentStyle = style
        switch SunTrackerCore.MapStyle.resolve(style) {
        case .streets:
            let config = MKStandardMapConfiguration()
            config.pointOfInterestFilter = .excludingAll
            map.preferredConfiguration = config
            map.overrideUserInterfaceStyle = .light
        case .dark:
            let config = MKStandardMapConfiguration()
            config.pointOfInterestFilter = .excludingAll
            map.preferredConfiguration = config
            map.overrideUserInterfaceStyle = .dark
        case .satellite:
            let config = MKHybridMapConfiguration()
            config.pointOfInterestFilter = .excludingAll
            map.preferredConfiguration = config
            map.overrideUserInterfaceStyle = .unspecified
        }
    }
}

final class SunMKMapView: MKMapView {
    weak var controller: MapKitController?
    var currentStyle: SunTrackerCore.MapStyle?

    override func layoutSubviews() {
        super.layoutSubviews()
        controller?.onLayout()
    }
}

struct MapKitMapView: UIViewRepresentable {
    let controller: MapKitController
    let mapStyle: SunTrackerCore.MapStyle
    let onLongPress: (GeoPoint) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(controller: controller, onLongPress: onLongPress)
    }

    func makeUIView(context: Context) -> SunMKMapView {
        let map = SunMKMapView(frame: .zero)
        map.controller = controller
        map.delegate = context.coordinator
        map.showsCompass = false
        map.showsScale = false
        map.isPitchEnabled = false
        map.isRotateEnabled = true
        map.insetsLayoutMarginsFromSafeArea = false
        let longPress = UILongPressGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.handleLongPress(_:)))
        map.addGestureRecognizer(longPress)
        controller.mapView = map
        controller.applyStyle(mapStyle)
        return map
    }

    func updateUIView(_ uiView: SunMKMapView, context: Context) {
        context.coordinator.onLongPress = onLongPress
        if uiView.currentStyle != mapStyle {
            controller.applyStyle(mapStyle)
        }
    }

    static func dismantleUIView(_ uiView: SunMKMapView, coordinator: Coordinator) {
        uiView.delegate = nil
        uiView.controller?.mapView = nil
    }

    @MainActor
    final class Coordinator: NSObject, MKMapViewDelegate {
        let controller: MapKitController
        var onLongPress: (GeoPoint) -> Void

        init(controller: MapKitController, onLongPress: @escaping (GeoPoint) -> Void) {
            self.controller = controller
            self.onLongPress = onLongPress
        }

        func mapViewDidChangeVisibleRegion(_ mapView: MKMapView) {
            controller.onCameraChanged()
        }

        func mapView(_ mapView: MKMapView, regionDidChangeAnimated animated: Bool) {
            controller.onCameraChanged()
        }

        func mapViewDidFinishLoadingMap(_ mapView: MKMapView) {
            controller.offline = false
        }

        func mapViewDidFailLoadingMap(_ mapView: MKMapView, withError error: Error) {
            controller.offline = true
        }

        @objc func handleLongPress(_ recognizer: UILongPressGestureRecognizer) {
            guard recognizer.state == .began, let map = recognizer.view as? MKMapView else { return }
            let pt = recognizer.location(in: map)
            let coord = map.convert(pt, toCoordinateFrom: map)
            guard coord.latitude.isFinite, coord.longitude.isFinite else { return }
            onLongPress(GeoPoint(
                latitude: clampDouble(coord.latitude, -90.0, 90.0),
                longitude: clampDouble(coord.longitude, -180.0, 180.0)
            ))
        }
    }
}
