package app.plainoss.arruler.ar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import app.plainoss.arruler.UiText
import app.plainoss.arruler.core.ClipPoint
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.Point3D
import app.plainoss.arruler.core.clipSpacePoint
import app.plainoss.arruler.core.projectToViewport
import app.plainoss.arruler.platform.ArCapture
import app.plainoss.arruler.platform.ArSession
import app.plainoss.arruler.resources.*
import kotlin.time.TimeMark
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import platform.Foundation.NSData
import platform.posix.memcpy

/**
 * The iOS AR session: the measurement logic of the Android `ArController` on top of ARKit, reached
 * through the host app's [ArKitBridge]. ARKit delivers frames on the main thread, so commands run
 * immediately against the latest frame instead of being queued for a render thread.
 */
@Stable
class ArKitSession(private val bridge: ArKitBridge) : ArSession, ArKitListener {
    /** The rendered camera view as JPEG, with the frame it shows. */
    class Capture(override val frame: ArFrame, val jpeg: ByteArray) : ArCapture

    var onFrame: ((ArFrame) -> Unit)? = null
    var onError: ((UiText) -> Unit)? = null
    var onPointAdded: (() -> Unit)? = null

    override var mode: MeasurementMode = MeasurementMode.DISTANCE

    val isSupported: Boolean get() = bridge.isSupported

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
    private var placementMessage: UiText? = null
    private var placementMessageUntil: TimeMark? = null
    private var pendingCapture: ((Result<ArCapture>) -> Unit)? = null

    /** Starts tracking after camera access is granted; from app activation and Retry. */
    fun resume() {
        if (running) return
        if (!bridge.isSupported) {
            reportError(Res.string.ar_error_unsupported_arkit)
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
        publishUnavailable(Res.string.ar_status_find_surface)
    }

    fun pause() {
        cancelCapture()
        if (running) bridge.pause()
        running = false
        latest = null
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    override fun CameraView(modifier: Modifier) {
        val description = stringResource(Res.string.ar_camera_description)
        UIKitView(
            factory = { bridge.cameraView() },
            modifier = modifier.semantics { contentDescription = description },
            // Taps belong to the Compose overlay above the camera.
            properties = UIKitInteropProperties(interactionMode = null, isNativeAccessibilityEnabled = false),
        )
    }

    override fun requestAddPoint() {
        val frame = latest ?: return
        addPoint(frame.width / 2f, frame.height / 2f)
    }

    override fun requestAddPoint(x: Float, y: Float) {
        if (x.isFinite() && y.isFinite()) addPoint(x, y)
    }

    private fun addPoint(x: Float, y: Float) {
        val frame = latest
        if (!running || frame == null) return
        syncMode()
        if (!isTracking(frame) || !anchors.all { isAnchorTracked(it, frame) }) {
            showPlacementMessage(UiText(Res.string.ar_place_wait_tracking))
            return publish(frame)
        }
        if (x !in 0f..frame.width.toFloat() || y !in 0f..frame.height.toFloat()) return
        val hit = bridge.raycast(x, y)
        if (hit == null) {
            showPlacementMessage(UiText(Res.string.ar_place_no_surface))
            return publish(frame)
        }
        val point = Point3D(hit.x, hit.y, hit.z)
        if (!point.isFinite) return
        // Create first: a failure must not erase a completed measurement.
        val anchor = bridge.addAnchor(hit)
        if (anchor == null) {
            showPlacementMessage(UiText(Res.string.ar_place_surface_lost))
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
        if ((mode == MeasurementMode.AREA && areaClosed) || mode.maximumPoints?.let { anchors.size >= it } == true)
            detachAnchors()
        if (anchors.size >= MAX_ANCHORS) {
            removeAnchor(anchor)
            showPlacementMessage(UiText(Res.string.ar_place_max_points, listOf(MAX_ANCHORS.toString())))
            return publish(frame)
        }
        track(anchor, point)
        anchors += anchor
        placementMessage = null
        onPointAdded?.invoke()
        publish(frame)
    }

    override fun closeArea() {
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

    override fun undo() {
        syncMode()
        selectedPointIndex = null
        if (mode == MeasurementMode.AREA && areaClosed) areaClosed = false
        else if (anchors.isNotEmpty()) removeAnchor(anchors.removeAt(anchors.lastIndex))
        publishNow()
    }

    override fun clear() {
        detachAnchors()
        publishNow()
    }

    override fun requestSelectPoint(index: Int) {
        if (index in anchors.indices) selectedPointIndex = index
        publishNow()
    }

    override fun requestCancelSelection() {
        selectedPointIndex = null
        publishNow()
    }

    override fun requestCapture(callback: (Result<ArCapture>) -> Unit) {
        check(running && latest != null) { "Camera is unavailable" }
        check(pendingCapture == null) { "A photo is already pending" }
        pendingCapture = callback
    }

    override fun cancelCapture() {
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
        reportError(
            when (failure) {
                ArKitFailure.UNSUPPORTED -> Res.string.ar_error_unsupported_arkit
                ArKitFailure.CAMERA_UNAVAILABLE -> Res.string.ar_error_camera_unavailable
                ArKitFailure.CAMERA_UNAUTHORIZED, ArKitFailure.OTHER -> Res.string.ar_error_start_failed
            }
        )
    }

    override fun onInterruption(interrupted: Boolean) {
        this.interrupted = interrupted
        if (interrupted) {
            cancelCapture()
            publishUnavailable(Res.string.ar_tracking_camera_busy)
        } else latest?.let(::publish)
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
        val viewProjection = frame.viewProjection.toFloatArray()
        // Keep homogeneous coordinates for endpoints outside the view; the overlay clips segments.
        val clipPoints = points.mapIndexed { index, point ->
            if (cameraTracking && isAnchorTracked(anchors[index], frame)) clipSpacePoint(point, viewProjection) else null
        }
        val targetClipPoint = target?.let { clipSpacePoint(it, viewProjection) }
        val message = placementMessage?.takeIf { placementMessageUntil?.hasPassedNow() == false }
        val status = when {
            interrupted -> UiText(Res.string.ar_tracking_camera_busy)
            !cameraTracking -> trackingMessage(frame.tracking)
            !anchorsTracking -> UiText(Res.string.ar_status_anchor_lost)
            message != null -> message
            target == null -> UiText(Res.string.ar_status_aim_textured)
            selectedPointIndex != null -> UiText(Res.string.ar_status_point_selected, listOf("${selectedPointIndex!! + 1}"))
            else -> UiText(Res.string.ar_status_surface_found)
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
                val jpeg = checkNotNull(bridge.snapshot()) { "Could not capture the camera" }.toByteArray()
                check(jpeg.isNotEmpty()) { "Could not capture the camera" }
                Capture(snapshot, jpeg)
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

    private fun showPlacementMessage(message: UiText) {
        placementMessage = message
        placementMessageUntil = TimeSource.Monotonic.markNow() + PLACEMENT_MESSAGE_MS
    }

    private fun trackingMessage(tracking: ArKitTracking) = UiText(
        when (tracking) {
            ArKitTracking.EXCESSIVE_MOTION -> Res.string.ar_tracking_motion
            ArKitTracking.INSUFFICIENT_FEATURES -> Res.string.ar_tracking_features
            else -> Res.string.ar_status_find_surface
        }
    )

    private fun publishUnavailable(message: StringResource) {
        lastPublished = lastPublished.copy(
            target = null,
            targetScreen = null,
            projectedPoints = lastPublished.projectedPoints.map { it.copy(visible = false) },
            clipPoints = List(lastPublished.points.size) { null },
            targetClipPoint = null,
            tracking = false,
            anchorsTracking = false,
            status = UiText(message),
        )
        onFrame?.invoke(lastPublished)
    }

    private fun reportError(message: StringResource) {
        publishUnavailable(message)
        onError?.invoke(UiText(message))
    }

    private companion object {
        const val FRAME_INTERVAL_MS = 50L
        const val MAX_ANCHORS = 128
        val PLACEMENT_MESSAGE_MS = 2.seconds
        val FRESH_ANCHOR = 1.seconds
    }
}

@OptIn(ExperimentalForeignApi::class)
internal fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val bytes = ByteArray(size)
    if (size > 0) bytes.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
    return bytes
}
