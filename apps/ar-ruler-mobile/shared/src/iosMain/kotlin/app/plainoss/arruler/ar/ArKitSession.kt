package app.plainoss.arruler.ar

import app.plainoss.arruler.core.ArText
import app.plainoss.arruler.core.ClipPoint
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.Point3D
import app.plainoss.arruler.core.clipSpacePoint
import app.plainoss.arruler.core.projectToViewport
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import platform.UIKit.UIImage

/**
 * The iOS AR session: the measurement logic of the Android `ArController` on top of ARKit, reached
 * through the host app's [ArKitBridge]. ARKit delivers frames on the main thread, so commands run
 * immediately against the latest frame instead of being queued for a render thread.
 */
class ArKitSession(private val bridge: ArKitBridge) : ArKitListener {
    /** The rendered camera view as UIImage, with the frame it shows. */
    class Capture(val frame: ArFrame, val image: UIImage)

    var onFrame: ((ArFrame) -> Unit)? = null
    var onError: ((ArText, Boolean) -> Unit)? = null
    var onPointAdded: (() -> Unit)? = null

    var mode: MeasurementMode = MeasurementMode.DISTANCE

    private val anchors = mutableListOf<String>()
    private val positions = mutableMapOf<String, Point3D>()
    /** Anchors added since the last ARKit frame, which does not list them yet. */
    private val freshAnchors = mutableMapOf<String, TimeMark>()
    private var latest: ArKitFrame? = null
    private var running = false
    private var interrupted = false
    private var resetNeeded = false
    private var selectedPointIndex: Int? = null
    private var areaClosed = false
    private var commandMode = MeasurementMode.DISTANCE
    private var lastDelivery: TimeMark? = null
    private var lastPublished = ArFrame()
    private var placementMessage: ArText? = null
    private var placementMessageUntil: TimeMark? = null
    private var pendingCapture: ((Result<Capture>) -> Unit)? = null

    /** Starts tracking after camera access is granted; from app activation and Retry. */
    fun resume() {
        if (running) return
        if (!bridge.isSupported) {
            reportError(ArText.ArErrorUnsupportedArkit, unauthorized = false)
            return
        }
        if (resetNeeded) {
            // A failed session loses its world coordinates; ARKit removes its anchors on reset.
            detachAnchors(removeFromSession = false)
            lastPublished = ArFrame()
        }
        latest = null
        interrupted = false
        bridge.run(this, reset = resetNeeded)
        resetNeeded = false
        running = true
        publishUnavailable(ArText.ArStatusFindSurface)
    }

    fun pause() {
        cancelCapture()
        if (running) bridge.pause()
        running = false
        latest = null
    }

    fun requestAddPoint() {
        val frame = latest ?: return
        addPoint(frame.width / 2f, frame.height / 2f)
    }

    fun requestAddPoint(x: Float, y: Float) {
        if (x.isFinite() && y.isFinite()) addPoint(x, y)
    }

    private fun addPoint(x: Float, y: Float) {
        val frame = latest
        if (!running || frame == null) return
        syncMode()
        if (!isTracking(frame) || !anchors.all { isAnchorTracked(it, frame) }) {
            showPlacementMessage(ArText.ArPlaceWaitTracking)
            return publish(frame)
        }
        if (x !in 0f..frame.width.toFloat() || y !in 0f..frame.height.toFloat()) return
        val hit = bridge.raycast(x, y)
        if (hit == null) {
            showPlacementMessage(ArText.ArPlaceNoSurface)
            return publish(frame)
        }
        val point = Point3D(hit.x, hit.y, hit.z)
        if (!point.isFinite) return
        // Create first: a failure must not erase a completed measurement.
        val anchor = bridge.addAnchor(hit)
        if (anchor == null) {
            showPlacementMessage(ArText.ArPlaceSurfaceLost)
            return publish(frame)
        }
        val replacing = selectedPointIndex
        if (replacing != null && replacing in anchors.indices) {
            removeAnchor(anchors[replacing])
            track(anchor, point)
            anchors[replacing] = anchor
            selectedPointIndex = null
            placementMessage = null
            onPointAdded?.invoke()
            return publish(frame)
        }
        if ((mode == MeasurementMode.AREA && areaClosed) || mode.maximumPoints?.let { anchors.size >= it } == true) {
            detachAnchors()
        }
        if (anchors.size >= MAX_ANCHORS) {
            removeAnchor(anchor)
            showPlacementMessage(ArText.ArPlaceMaxPoints(MAX_ANCHORS))
            return publish(frame)
        }
        track(anchor, point)
        anchors += anchor
        placementMessage = null
        onPointAdded?.invoke()
        publish(frame)
    }

    fun closeArea() {
        val frame = latest ?: return
        if (!running) return
        syncMode()
        if (mode == MeasurementMode.AREA && !areaClosed && anchors.size >= 3 && isTracking(frame) &&
            anchors.all { isAnchorTracked(it, frame) } && selectedPointIndex == null
        ) {
            areaClosed = true
            placementMessage = null
        }
        publish(frame)
    }

    fun undo() {
        syncMode()
        selectedPointIndex = null
        if (mode == MeasurementMode.AREA && areaClosed) areaClosed = false
        else if (anchors.isNotEmpty()) removeAnchor(anchors.removeAt(anchors.lastIndex))
        publishNow()
    }

    fun clear() {
        detachAnchors()
        publishNow()
    }

    fun requestSelectPoint(index: Int) {
        if (index in anchors.indices) selectedPointIndex = index
        publishNow()
    }

    fun requestCancelSelection() {
        selectedPointIndex = null
        publishNow()
    }

    fun requestCapture(callback: (Result<Capture>) -> Unit) {
        check(running && latest != null) { "Camera is unavailable" }
        check(pendingCapture == null) { "A photo is already pending" }
        pendingCapture = callback
    }

    /** Swift-friendly capture entrypoint avoiding Kotlin inline Result boxing across ObjC/Swift. */
    fun requestSwiftCapture(onSuccess: (Capture) -> Unit, onFailure: (String) -> Unit) {
        if (!running || latest == null) {
            onFailure("Camera is unavailable")
            return
        }
        if (pendingCapture != null) {
            onFailure("A photo is already pending")
            return
        }
        pendingCapture = { result ->
            result.fold(
                onSuccess = onSuccess,
                onFailure = { onFailure(it.message ?: "Capture failed") },
            )
        }
    }

    fun cancelCapture() {
        pendingCapture?.let {
            pendingCapture = null
            it(Result.failure(IllegalStateException("Capture cancelled")))
        }
    }

    override fun onFrame(frame: ArKitFrame) {
        if (!running) return
        latest = frame
        freshAnchors.keys.removeAll { it in frame.anchors }
        val elapsed = lastDelivery?.elapsedNow()?.inWholeMilliseconds
        if (pendingCapture == null && elapsed != null && elapsed < FRAME_INTERVAL_MS) return
        publish(frame)
    }

    override fun onSessionFailed(failure: ArKitFailure) {
        cancelCapture()
        running = false
        resetNeeded = true
        latest = null
        when (failure) {
            ArKitFailure.UNSUPPORTED -> reportError(ArText.ArErrorUnsupportedArkit, unauthorized = false)
            ArKitFailure.CAMERA_UNAVAILABLE -> reportError(ArText.ArErrorCameraUnavailable, unauthorized = false)
            ArKitFailure.CAMERA_UNAUTHORIZED -> reportError(ArText.ArErrorCameraDisabled, unauthorized = true)
            ArKitFailure.OTHER -> reportError(ArText.ArErrorStartFailed, unauthorized = false)
        }
    }

    override fun onInterruption(interrupted: Boolean) {
        this.interrupted = interrupted
        if (interrupted) {
            cancelCapture()
            publishUnavailable(ArText.ArTrackingCameraBusy)
        } else {
            latest?.let(::publish)
        }
    }

    private fun isTracking(frame: ArKitFrame) = !interrupted && frame.tracking == ArKitTracking.NORMAL

    /** ARKit lists a new anchor from the next frame on; until then it counts as tracked. */
    private fun isAnchorTracked(id: String, frame: ArKitFrame) =
        id in frame.anchors || freshAnchors[id]?.let { it.elapsedNow() < FRESH_ANCHOR } == true

    /** A mode change starts a new area, as on Android. */
    private fun syncMode() {
        if (commandMode != mode) {
            areaClosed = false
            commandMode = mode
        }
    }

    private fun publishNow() {
        val frame = latest
        if (running && frame != null) return publish(frame)
        // Paused: show the edit without projections until the camera returns.
        lastPublished = lastPublished.copy(
            points = anchors.map { positions.getValue(it) },
            projectedPoints = anchors.map { ScreenPoint(0f, 0f, false) },
            clipPoints = anchors.map { null },
            target = null,
            targetScreen = null,
            targetClipPoint = null,
            selectedPointIndex = selectedPointIndex,
            mode = mode,
            areaClosed = areaClosed,
        )
        onFrame?.invoke(lastPublished)
    }

    private fun publish(frame: ArKitFrame) {
        syncMode()
        lastDelivery = TimeSource.Monotonic.markNow()
        val cameraTracking = isTracking(frame)
        frame.anchors.forEach { (id, point) -> if (id in positions) positions[id] = Point3D(point.x, point.y, point.z) }
        val anchorsTracking = anchors.all { isAnchorTracked(it, frame) }
        val points = anchors.map { positions.getValue(it) }
        val target = if (cameraTracking) bridge.raycast(frame.width / 2f, frame.height / 2f)
            ?.let { Point3D(it.x, it.y, it.z) }?.takeIf { it.isFinite } else null
        val viewProjection = frame.viewProjection
        // Keep homogeneous coordinates for endpoints outside the view; the overlay clips segments.
        val clipPoints = points.mapIndexed { index, point ->
            if (cameraTracking && isAnchorTracked(anchors[index], frame)) clipSpacePoint(point, viewProjection) else null
        }
        val targetClipPoint = target?.let { clipSpacePoint(it, viewProjection) }
        val message = placementMessage?.takeIf { placementMessageUntil?.hasPassedNow() == false }
        val status = when {
            interrupted -> ArText.ArTrackingCameraBusy
            !cameraTracking -> trackingMessage(frame.tracking)
            !anchorsTracking -> ArText.ArStatusAnchorLost
            message != null -> message
            target == null -> ArText.ArStatusAimTextured
            selectedPointIndex != null -> ArText.ArStatusPointSelected(selectedPointIndex!! + 1)
            else -> ArText.ArStatusSurfaceFound
        }
        val snapshot = ArFrame(
            points = points,
            projectedPoints = clipPoints.map { project(it, frame) },
            target = target,
            targetScreen = targetClipPoint?.let { project(it, frame) },
            tracking = cameraTracking,
            status = status,
            width = frame.width,
            height = frame.height,
            anchorsTracking = anchorsTracking,
            selectedPointIndex = selectedPointIndex,
            mode = mode,
            clipPoints = clipPoints,
            targetClipPoint = targetClipPoint,
            areaClosed = areaClosed,
        )
        pendingCapture?.let { callback ->
            pendingCapture = null
            callback(runCatching {
                check(cameraTracking && anchorsTracking && selectedPointIndex == null) {
                    "Wait for tracking to recover before saving"
                }
                val image = checkNotNull(bridge.snapshot()) { "Could not capture the camera" }
                Capture(snapshot, image)
            })
        }
        lastPublished = snapshot
        onFrame?.invoke(snapshot)
    }

    private fun project(point: ClipPoint?, frame: ArKitFrame): ScreenPoint {
        val projected = point?.let { projectToViewport(it, frame.width, frame.height) }
            ?: return ScreenPoint(0f, 0f, false)
        return ScreenPoint(projected.x.toFloat(), projected.y.toFloat())
    }

    private fun track(anchor: String, point: Point3D) {
        positions[anchor] = point
        freshAnchors[anchor] = TimeSource.Monotonic.markNow()
    }

    private fun removeAnchor(id: String) {
        positions.remove(id)
        freshAnchors.remove(id)
        bridge.removeAnchor(id)
    }

    private fun detachAnchors(removeFromSession: Boolean = true) {
        if (removeFromSession) anchors.forEach(bridge::removeAnchor)
        anchors.clear()
        positions.clear()
        freshAnchors.clear()
        selectedPointIndex = null
        areaClosed = false
        placementMessage = null
    }

    private fun showPlacementMessage(message: ArText) {
        placementMessage = message
        placementMessageUntil = TimeSource.Monotonic.markNow() + PLACEMENT_MESSAGE_MS
    }

    private fun trackingMessage(tracking: ArKitTracking): ArText =
        when (tracking) {
            ArKitTracking.EXCESSIVE_MOTION -> ArText.ArTrackingMotion
            ArKitTracking.INSUFFICIENT_FEATURES -> ArText.ArTrackingFeatures
            else -> ArText.ArStatusFindSurface
        }

    private fun publishUnavailable(message: ArText) {
        lastPublished = lastPublished.copy(
            target = null,
            targetScreen = null,
            projectedPoints = lastPublished.projectedPoints.map { it.copy(visible = false) },
            clipPoints = List(lastPublished.points.size) { null },
            targetClipPoint = null,
            tracking = false,
            anchorsTracking = false,
            status = message,
        )
        onFrame?.invoke(lastPublished)
    }

    private fun reportError(message: ArText, unauthorized: Boolean) {
        publishUnavailable(message)
        onError?.invoke(message, unauthorized)
    }

    private companion object {
        const val FRAME_INTERVAL_MS = 50L
        const val MAX_ANCHORS = 128
        val PLACEMENT_MESSAGE_MS = 2.seconds
        val FRESH_ANCHOR = 1.seconds
    }
}
