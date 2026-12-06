package app.plainoss.suntracker.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.UIKitView
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.ui.map.MapController
import app.plainoss.suntracker.ui.map.MapStyles
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGPoint
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectZero
import platform.CoreLocation.CLLocationCoordinate2DMake
import platform.Foundation.NSError
import platform.Foundation.NSSelectorFromString
import platform.MapKit.MKHybridMapConfiguration
import platform.MapKit.MKMapCamera
import platform.MapKit.MKMapPointForCoordinate
import platform.MapKit.MKMapPointMake
import platform.MapKit.MKMapView
import platform.MapKit.MKMapViewDelegateProtocol
import platform.MapKit.MKMetersBetweenMapPoints
import platform.MapKit.MKMetersPerMapPointAtLatitude
import platform.MapKit.MKCoordinateForMapPoint
import platform.MapKit.MKStandardMapConfiguration
import platform.UIKit.UIEdgeInsetsMake
import platform.UIKit.UIGestureRecognizerStateBegan
import platform.UIKit.UILongPressGestureRecognizer
import platform.UIKit.UIUserInterfaceStyle
import platform.darwin.NSObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/** Apple Maps under the sun overlay. Needs no API key; Apple's logo and legal link stay visible. */
internal object MapKitPlatform : MapPlatform {
    @Composable
    override fun rememberController(): MapController = remember { MapKitController() }

    @Composable
    override fun MapView(controller: MapController, style: MapStyle, onLongPress: (GeoPoint) -> Unit, modifier: Modifier) {
        MapKitView(controller as MapKitController, style, onLongPress, modifier)
    }
}

/**
 * The live MapKit map; see [MapController]. Compose works in pixels and UIKit in points, so
 * every conversion goes through [density]. Zoom levels are Google's (world 256 points wide at
 * zoom 0), which in MapKit's Web Mercator map points is `2^28 / (256 · 2^zoom)`
 * map points per screen point.
 */
@Stable
@OptIn(ExperimentalForeignApi::class)
internal class MapKitController : MapController {
    var mapView: SunMapView? = null
        set(value) {
            field = value
            if (value == null) {
                isReady = false
                positioned = false
                paddingTop = 0.0
                paddingBottom = 0.0
            }
        }

    var density = 1.0

    override var isReady by mutableStateOf(false)
        private set
    override var cameraVersion by mutableIntStateOf(0)
        private set
    override var bearing by mutableDoubleStateOf(0.0)
        private set
    override var offline by mutableStateOf(false)
        internal set

    private var positioned = false
    private var paddingTop = 0.0
    private var paddingBottom = 0.0

    internal fun onLayout() {
        val map = mapView ?: return
        if (!isReady && map.bounds.useContents { size.width > 0 && size.height > 0 }) isReady = true
    }

    internal fun onCameraChanged() {
        mapView?.let { bearing = it.camera.heading }
        cameraVersion++
    }

    override fun toScreen(point: GeoPoint): Offset? {
        cameraVersion // Subscribe draw code to camera changes.
        val map = mapView ?: return null
        return map.convertCoordinate(CLLocationCoordinate2DMake(point.latitude, point.longitude), toPointToView = map)
            .useContents { Offset((x * density).toFloat(), (y * density).toFloat()) }
    }

    override fun fromScreen(offset: Offset): GeoPoint? {
        val map = mapView ?: return null
        return coordinateAt(map, CGPointMake(offset.x / density, offset.y / density))
    }

    override fun cameraTarget(): GeoPoint? {
        cameraVersion
        val map = mapView ?: return null
        val (width, height) = map.bounds.useContents { size.width to size.height }
        return coordinateAt(map, CGPointMake(width / 2, paddingTop + (height - paddingTop - paddingBottom) / 2))
    }

    private fun coordinateAt(map: MKMapView, point: CValue<CGPoint>): GeoPoint =
        map.convertPoint(point, toCoordinateFromView = map).useContents {
            GeoPoint(latitude.coerceIn(-90.0, 90.0), longitude.coerceIn(-180.0, 180.0))
        }

    override fun focus(point: GeoPoint, zoom: Double, topPaddingPx: Float, bottomPaddingPx: Float) {
        val map = mapView ?: return
        setPadding(topPaddingPx.toInt(), bottomPaddingPx.toInt())
        val (width, height) = map.bounds.useContents { size.width to size.height }
        if (width <= 0 || height <= 0) return
        val heading = map.camera.heading
        val mapPointsPerPoint = WORLD_MAP_POINTS / (WORLD_POINTS_AT_ZOOM_0 * 2.0.pow(zoom))

        // The point goes to the middle of the uncovered area, which sits dy points below the view's centre.
        val dy = (paddingTop - paddingBottom) / 2
        val h = heading * PI / 180
        val target = MKMapPointForCoordinate(CLLocationCoordinate2DMake(point.latitude, point.longitude))
        val center = target.useContents { MKMapPointMake(x + dy * mapPointsPerPoint * sin(h), y - dy * mapPointsPerPoint * cos(h)) }
        val centerCoordinate = MKCoordinateForMapPoint(center)

        // MapKit's camera takes a distance, not a zoom: scale the current one by the change in metres per point.
        val wantedMetersPerPoint = mapPointsPerPoint * MKMetersPerMapPointAtLatitude(point.latitude)
        val currentMetersPerPoint = metersPerPoint(map, width, height)
        val distance = if (currentMetersPerPoint > 0 && map.camera.centerCoordinateDistance > 0) {
            map.camera.centerCoordinateDistance * wantedMetersPerPoint / currentMetersPerPoint
        } else {
            // Before the first layout: a pinhole camera with MapKit's roughly 30° vertical field of view.
            wantedMetersPerPoint * height / (2 * tan(15 * PI / 180))
        }
        val camera = MKMapCamera.cameraLookingAtCenterCoordinate(centerCoordinate, fromDistance = distance, pitch = 0.0, heading = heading)
        map.setCamera(camera, animated = positioned)
        positioned = true
    }

    /** Ground metres per screen point across the middle of the view. */
    private fun metersPerPoint(map: MKMapView, width: Double, height: Double): Double {
        val span = width / 4
        val a = map.convertPoint(CGPointMake(width / 2 - span, height / 2), toCoordinateFromView = map)
        val b = map.convertPoint(CGPointMake(width / 2 + span, height / 2), toCoordinateFromView = map)
        val meters = MKMetersBetweenMapPoints(MKMapPointForCoordinate(a), MKMapPointForCoordinate(b))
        return if (meters.isFinite()) meters / (2 * span) else 0.0
    }

    override fun setPadding(top: Int, bottom: Int) {
        val map = mapView ?: return
        val topPt = top / density
        val bottomPt = bottom / density
        if (topPt == paddingTop && bottomPt == paddingBottom) return
        paddingTop = topPt
        paddingBottom = bottomPt
        // MapKit keeps its logo and legal link inside the layout margins.
        map.layoutMargins = UIEdgeInsetsMake(topPt, 0.0, bottomPt, 0.0)
    }

    override fun resetNorth() {
        val map = mapView ?: return
        val camera = map.camera.copy() as MKMapCamera
        camera.heading = 0.0
        map.setCamera(camera, animated = true)
    }

    override fun retryStyle() {
        val map = mapView ?: return
        offline = false
        map.style?.let { applyStyle(it) }
    }

    internal fun applyStyle(style: MapStyle) {
        val map = mapView ?: return
        map.style = style
        when (MapStyles.resolve(style)) {
            MapStyle.Streets -> {
                map.preferredConfiguration = MKStandardMapConfiguration()
                map.overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleLight
            }
            MapStyle.Dark -> {
                map.preferredConfiguration = MKStandardMapConfiguration()
                map.overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleDark
            }
            MapStyle.Satellite -> {
                map.preferredConfiguration = MKHybridMapConfiguration()
                map.overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleUnspecified
            }
        }
    }

    private companion object {
        const val WORLD_POINTS_AT_ZOOM_0 = 256.0

        /** `MKMapSizeWorld.width`: MapKit's map is 2^28 map points wide. */
        const val WORLD_MAP_POINTS = 268_435_456.0
    }
}

/** An [MKMapView] that tells its controller when it has a size, so camera calls can start. */
@OptIn(ExperimentalForeignApi::class)
internal class SunMapView(private val controller: MapKitController) : MKMapView(frame = CGRectZero.readValue()) {
    var style: MapStyle? = null

    override fun layoutSubviews() {
        super.layoutSubviews()
        controller.onLayout()
    }
}

@OptIn(ExperimentalForeignApi::class)
private class MapDelegate(private val controller: MapKitController) : NSObject(), MKMapViewDelegateProtocol {
    override fun mapViewDidChangeVisibleRegion(mapView: MKMapView) = controller.onCameraChanged()

    override fun mapView(mapView: MKMapView, regionDidChangeAnimated: Boolean) = controller.onCameraChanged()

    override fun mapViewDidFinishLoadingMap(mapView: MKMapView) {
        controller.offline = false
    }

    override fun mapViewDidFailLoadingMap(mapView: MKMapView, withError: NSError) {
        controller.offline = true
    }
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private class LongPressTarget(var onPress: (GeoPoint) -> Unit) : NSObject() {
    @ObjCAction
    fun handleLongPress(recognizer: UILongPressGestureRecognizer) {
        if (recognizer.state != UIGestureRecognizerStateBegan) return
        val map = recognizer.view as? MKMapView ?: return
        val point = recognizer.locationInView(map)
        map.convertPoint(point, toCoordinateFromView = map).useContents {
            onPress(GeoPoint(latitude.coerceIn(-90.0, 90.0), longitude.coerceIn(-180.0, 180.0)))
        }
    }
}

/**
 * The MapKit view hosted in Compose. Apple's own compass and scale are hidden because the screen
 * has its own buttons; rotation stays on, tilt and 3D buildings are off like on Android.
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
private fun MapKitView(controller: MapKitController, mapStyle: MapStyle, onLongPress: (GeoPoint) -> Unit, modifier: Modifier) {
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    controller.density = LocalDensity.current.density.toDouble()
    val delegate = remember(controller) { MapDelegate(controller) }
    val longPress = remember { LongPressTarget { currentOnLongPress(it) } }
    val mapView = remember(controller) {
        SunMapView(controller).apply {
            this.delegate = delegate
            showsCompass = false
            showsScale = false
            pitchEnabled = false
            rotateEnabled = true
            showsBuildings = false
            insetsLayoutMarginsFromSafeArea = false
            addGestureRecognizer(UILongPressGestureRecognizer(target = longPress, action = NSSelectorFromString("handleLongPress:")))
        }
    }

    DisposableEffect(mapView) {
        controller.mapView = mapView
        onDispose {
            mapView.delegate = null
            controller.mapView = null
        }
    }

    LaunchedEffect(mapView, mapStyle) { controller.applyStyle(mapStyle) }

    UIKitView(factory = { mapView }, modifier = modifier)
}
