package app.plainoss.arruler.ar

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import app.plainoss.arruler.UiText
import app.plainoss.arruler.platform.ArCapture
import app.plainoss.arruler.platform.ArSession
import app.plainoss.arruler.R
import app.plainoss.arruler.core.ClipPoint
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.Point3D
import app.plainoss.arruler.core.clipSpacePoint
import app.plainoss.arruler.core.projectToViewport
import com.google.ar.core.Anchor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Camera
import com.google.ar.core.Config
import com.google.ar.core.DepthPoint
import com.google.ar.core.Frame
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Point
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.DeadlineExceededException
import com.google.ar.core.exceptions.NotTrackingException
import com.google.ar.core.exceptions.ResourceExhaustedException
import com.google.ar.core.exceptions.UnavailableApkTooOldException
import com.google.ar.core.exceptions.UnavailableArcoreNotInstalledException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableSdkTooOldException
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicLong
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.concurrent.thread
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource

/**
 * Android-only AR adapter. Lifecycle and callbacks belong to the main thread; frame, hit-test, and
 * anchor operations belong exclusively to the GL thread. The shared module stays ARCore-free.
 */
class ArController(private val activity: Activity) : GLSurfaceView.Renderer, ArSession {
    /** The camera image as bottom-up RGBA rows, as GL reads it, with the frame it shows. */
    class Capture(override val frame: ArFrame, val rgba: ByteArray) : ArCapture
    private val captureGeneration = AtomicLong(0L)
    private val captureRequest = AtomicReference<((Result<ArCapture>) -> Unit)?>(null)

    override fun requestCapture(callback: (Result<ArCapture>) -> Unit) {
        checkMainThread()
        check(sessionRunning && !destroyed) { "Camera is unavailable" }
        val generation = captureGeneration.get()
        @Suppress("DEPRECATION") val rotation = activity.windowManager.defaultDisplay.rotation
        check(captureRequest.compareAndSet(null) { result ->
            @Suppress("DEPRECATION") val currentRotation = activity.windowManager.defaultDisplay.rotation
            callback(if (generation == captureGeneration.get() && rotation == currentRotation) result
                else Result.failure(IllegalStateException("Camera changed during capture")))
        }) { "A photo is already pending" }
    }

    override fun cancelCapture() {
        captureGeneration.incrementAndGet()
        captureRequest.getAndSet(null)?.invoke(Result.failure(IllegalStateException("Capture cancelled")))
    }

    var onFrame: ((ArFrame) -> Unit)? = null
    var onError: ((UiText) -> Unit)? = null
    var onPointAdded: (() -> Unit)? = null

    @Volatile override var mode: MeasurementMode = MeasurementMode.DISTANCE

    private val main = Handler(Looper.getMainLooper())
    private val commands = ConcurrentLinkedQueue<Command>()
    private val commandRevision = AtomicLong(0L)
    private val anchors = mutableListOf<Anchor>()
    private val clearedAnchors = mutableListOf<Anchor>()
    private var clearedAreaClosed = false
    private var clearedMode: MeasurementMode? = null
    private val background = CameraBackground()
    private val errorPending = AtomicBoolean(false)
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val viewProjection = FloatArray(16)
    private val planeNormal = FloatArray(3)
    private val pendingFrame = AtomicReference<PendingFrame?>(null)
    private val framePostPending = AtomicBoolean(false)
    private val deliverPendingFrame = Runnable {
        framePostPending.set(false)
        val pending = pendingFrame.getAndSet(null) ?: return@Runnable
        if (
            !destroyed &&
                sessionRunning &&
                !errorPending.get() &&
                pending.revision == commandRevision.get()
        ) {
            lastPublished = pending.snapshot
            onFrame?.invoke(pending.snapshot)
        }
    }

    @Volatile private var session: Session? = null
    @Volatile private var sessionRunning = false
    @Volatile private var destroyed = false
    private var surface: GLSurfaceView? = null
    private var surfaceRunning = false
    private var activityResumed = false
    private var installRequested = false
    private var availabilityChecks = 0
    private var width = 0
    private var height = 0
    private var displayRotation = -1
    private var displayGeometryDirty = true
    private var textureSession: Session? = null
    private var backgroundReady = false
    private var selectedPointIndex: Int? = null
    private var areaClosed = false
    private var commandMode = MeasurementMode.DISTANCE
    private var lastPublished: ArFrame = ArFrame()
    private var placementMessage: UiText? = null
    private var placementMessageUntil = 0L
    private val checkAvailabilityAgain = Runnable {
        if (activityResumed && !destroyed) startSession()
    }

    /** Safe whether Compose creates this before or after the activity's first onResume. */
    fun createView(): GLSurfaceView {
        checkMainThread()
        check(!destroyed) { "The AR controller has been destroyed" }
        surface?.let {
            return it
        }
        return GLSurfaceView(activity).also { cameraView ->
            cameraView.setEGLContextClientVersion(2)
            cameraView.setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            cameraView.preserveEGLContextOnPause = true
            cameraView.setRenderer(this)
            cameraView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            // GLSurfaceView starts unpaused. Explicitly synchronize it with the session before it
            // is attached; update() must never race Session.pause().
            cameraView.onPause()
            surface = cameraView
            if (sessionRunning) {
                cameraView.onResume()
                surfaceRunning = true
            }
        }
    }

    @Composable
    override fun CameraView(modifier: Modifier) {
        val description = stringResource(R.string.ar_camera_description)
        AndroidView(
            factory = { createView() },
            modifier = modifier,
            update = { it.contentDescription = description },
        )
    }

    /** Call after camera permission is granted, from onResume and from an explicit Retry action. */
    fun resume() {
        checkMainThread()
        if (destroyed) return
        activityResumed = true
        availabilityChecks = 0
        main.removeCallbacks(checkAvailabilityAgain)
        startSession()
    }

    fun pause() {
        checkMainThread()
        activityResumed = false
        cancelCapture()
        main.removeCallbacks(checkAvailabilityAgain)
        stopSession()
    }

    fun destroy() {
        checkMainThread()
        if (destroyed) return
        pause()
        destroyed = true
        pendingFrame.set(null)
        main.removeCallbacks(deliverPendingFrame)
        framePostPending.set(false)
        onFrame = null
        onError = null
        onPointAdded = null
        commands.clear()
        val closing = session
        session = null
        // pause has joined the renderer. No ARCore object can be accessed after this point.
        // ARCore documents that close can take seconds, so do not block activity teardown.
        if (closing != null)
            thread(name = "arcore-close") {
                runCatching { closing.close() }
                    .onFailure { Log.w(TAG, "Unable to close the AR session", it) }
            }
    }

    /** Add the surface currently under the center crosshair. Re-hit-tested on the next frame. */
    override fun requestAddPoint() {
        if (sessionRunning) enqueue(Command.Add(null, null))
    }

    /** x and y are physical pixels relative to the GLSurfaceView, not the whole activity. */
    override fun requestAddPoint(x: Float, y: Float) {
        if (sessionRunning && x.isFinite() && y.isFinite()) enqueue(Command.Add(x, y))
    }

    /** Close the current polygon without adding a duplicate anchor at its first corner. */
    override fun closeArea() {
        if (sessionRunning) enqueue(Command.CloseArea)
    }

    override fun undo() {
        if (destroyed) return
        val revision = enqueue(Command.Undo)
        publishCommandState(revision) {
            val reopening = mode == MeasurementMode.AREA && it.areaClosed
            // Queued placements may not be published yet. Treat this optimistic UI update as
            // pending until the GL frame confirms the exact resulting geometry; saving it early
            // could otherwise save one point too few after a rapid Add → Undo sequence.
            it.copy(
                points = if (reopening) it.points else it.points.dropLast(1),
                projectedPoints =
                    if (reopening) it.projectedPoints else it.projectedPoints.dropLast(1),
                clipPoints = if (reopening) it.clipPoints else it.clipPoints.dropLast(1),
                targetScreen = null,
                targetClipPoint = null,
                selectedPointIndex = null,
                tracking = false,
                anchorsTracking = false,
                status = UiText(R.string.ar_status_updating),
                mode = mode,
                areaClosed = false,
            )
        }
    }

    override fun clear() {
        if (destroyed) return
        val revision = enqueue(Command.Clear)
        publishCommandState(revision) {
            it.copy(
                points = emptyList(),
                projectedPoints = emptyList(),
                clipPoints = emptyList(),
                targetScreen = null,
                targetClipPoint = null,
                selectedPointIndex = null,
                anchorsTracking = true,
                mode = mode,
                areaClosed = false,
            )
        }
    }

    override fun restoreCleared() {
        if (destroyed) return
        enqueue(Command.RestoreCleared)
    }

    override fun requestSelectPoint(index: Int) {
        if (!destroyed) enqueue(Command.Select(index))
    }

    override fun requestCancelSelection() {
        if (!destroyed) enqueue(Command.CancelSelection)
    }

    private fun enqueue(command: Command): Long {
        // Publish the queue entry before its revision. The GL thread captures a revision BEFORE
        // consuming the queue, so a snapshot can never claim to include an unprocessed command.
        commands.add(command)
        return commandRevision.incrementAndGet()
    }

    private fun publishCommandState(revision: Long, transform: (ArFrame) -> ArFrame) {
        val publish = {
            if (!destroyed && revision == commandRevision.get()) {
                lastPublished = transform(lastPublished)
                onFrame?.invoke(lastPublished)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) publish() else main.post { publish() }
    }

    private fun startSession() {
        if (!activityResumed || destroyed || sessionRunning) return
        if (
            activity.checkSelfPermission(Manifest.permission.CAMERA) !=
                PackageManager.PERMISSION_GRANTED
        ) {
            publishUnavailable(R.string.ar_status_permission_needed)
            return
        }
        try {
            val current =
                session
                    ?: run {
                        val apk = ArCoreApk.getInstance()
                        val availability = apk.checkAvailability(activity)
                        when {
                            availability.isUnsupported -> {
                                reportError(R.string.ar_error_unsupported)
                                return
                            }
                            availability.isTransient -> {
                                publishUnavailable(R.string.ar_status_checking_support)
                                if (++availabilityChecks <= MAX_AVAILABILITY_CHECKS) {
                                    main.postDelayed(checkAvailabilityAgain, 250L)
                                } else {
                                    reportError(R.string.ar_error_check_failed)
                                }
                                return
                            }
                            availability.isUnknown -> {
                                reportError(R.string.ar_error_check_failed)
                                return
                            }
                        }
                        when (apk.requestInstall(activity, !installRequested)) {
                            ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                                installRequested = true
                                publishUnavailable(R.string.ar_status_install_services)
                                return
                            }
                            ArCoreApk.InstallStatus.INSTALLED -> Unit
                        }
                        Session(activity).also { newSession ->
                            try {
                                val config =
                                    Config(newSession).apply {
                                        planeFindingMode =
                                            Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                                        focusMode = Config.FocusMode.AUTO
                                        lightEstimationMode = Config.LightEstimationMode.DISABLED
                                        instantPlacementMode = Config.InstantPlacementMode.DISABLED
                                        depthMode =
                                            if (
                                                newSession.isDepthModeSupported(
                                                    Config.DepthMode.AUTOMATIC
                                                )
                                            ) {
                                                Config.DepthMode.AUTOMATIC
                                            } else Config.DepthMode.DISABLED
                                    }
                                newSession.configure(config)
                            } catch (error: Exception) {
                                thread(name = "arcore-close") { newSession.close() }
                                throw error
                            }
                            session = newSession
                        }
                    }
            current.resume()
            errorPending.set(false)
            sessionRunning = true
            surface?.let {
                if (!surfaceRunning) {
                    it.onResume()
                    surfaceRunning = true
                }
            }
            publishUnavailable(R.string.ar_status_find_surface)
        } catch (error: Exception) {
            Log.e(TAG, "Could not resume the AR session", error)
            if (error is UnavailableUserDeclinedInstallationException) installRequested = false
            reportError(
                when (error) {
                    is UnavailableUserDeclinedInstallationException ->
                        R.string.ar_error_install_declined
                    is UnavailableArcoreNotInstalledException,
                    is UnavailableApkTooOldException ->
                        R.string.ar_error_install_update
                    is UnavailableSdkTooOldException ->
                        R.string.ar_error_app_too_old
                    is UnavailableDeviceNotCompatibleException ->
                        R.string.ar_error_unsupported
                    is CameraNotAvailableException ->
                        R.string.ar_error_camera_unavailable
                    is SecurityException ->
                        R.string.ar_error_camera_disabled
                    else -> R.string.ar_error_start_failed
                }
            )
        }
    }

    private fun stopSession() {
        val wasRunning = sessionRunning
        sessionRunning = false
        commandRevision.incrementAndGet()
        pendingFrame.set(null)
        main.removeCallbacks(deliverPendingFrame)
        framePostPending.set(false)
        // This order is required by ARCore: first stop calls to update(), then pause the session.
        if (surfaceRunning) {
            surface?.onPause()
            surfaceRunning = false
        }
        if (wasRunning)
            runCatching { session?.pause() }
                .onFailure { Log.w(TAG, "Unable to pause the AR session", it) }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
            GLES20.glClearColor(0.025f, 0.035f, 0.05f, 1f)
            backgroundReady = false
            background.create()
            backgroundReady = true
            textureSession = null
            displayGeometryDirty = true
        } catch (error: RuntimeException) {
            failRendering(R.string.ar_error_display_failed, "Could not initialize the camera display", error)
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        this.width = width
        this.height = height
        GLES20.glViewport(0, 0, width, height)
        displayGeometryDirty = true
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val current = session ?: return
        if (!sessionRunning || destroyed || errorPending.get() || width <= 0 || height <= 0) return
        try {
            if (!backgroundReady) {
                background.create()
                backgroundReady = true
                textureSession = null
            }
            if (textureSession !== current) {
                current.setCameraTextureName(background.textureId)
                textureSession = current
            }
            @Suppress("DEPRECATION") val rotation = activity.windowManager.defaultDisplay.rotation
            if (displayGeometryDirty || displayRotation != rotation) {
                current.setDisplayGeometry(rotation, width, height)
                displayRotation = rotation
                displayGeometryDirty = false
            }
            val frame = current.update()
            background.draw(frame)
            val camera = frame.camera
            val cameraTracking = camera.trackingState == TrackingState.TRACKING
            if (
                !cameraTracking && camera.trackingFailureReason == TrackingFailureReason.BAD_STATE
            ) {
                failRendering(
                    R.string.ar_error_tracking_unrecoverable,
                    "Tracking could not recover",
                    IllegalStateException("ARCore reported a bad tracking state"),
                    resetSession = true,
                )
                return
            }
            val frameRevision = commandRevision.get()
            processCommands(frame, cameraTracking)
            val anchorsTracking = anchors.all { it.trackingState == TrackingState.TRACKING }
            val now = SystemClock.uptimeMillis()
            val points = anchors.map { it.pose.toPoint() }
            val target =
                if (cameraTracking) findHit(frame, width / 2f, height / 2f)?.hitPose?.toPoint()
                else null
            camera.getProjectionMatrix(projection, 0, 0.05f, 100f)
            camera.getViewMatrix(view, 0)
            Matrix.multiplyMM(viewProjection, 0, projection, 0, view, 0)
            // Keep finite homogeneous coordinates even when an endpoint is outside the viewport
            // or behind the camera. The overlay clips the complete segment before dividing by w;
            // requiring both endpoint markers to be visible would erase an otherwise visible line.
            val clipPoints = points.mapIndexed { index, point ->
                if (cameraTracking && anchors[index].trackingState == TrackingState.TRACKING) {
                    clipSpacePoint(point, viewProjection)
                } else null
            }
            val targetClipPoint = target?.let { clipSpacePoint(it, viewProjection) }
            val status =
                when {
                    !cameraTracking -> trackingMessage(camera)
                    !anchorsTracking ->
                        UiText(R.string.ar_status_anchor_lost)
                    placementMessage != null && now < placementMessageUntil -> placementMessage!!
                    target == null -> UiText(R.string.ar_status_aim_textured)
                    selectedPointIndex != null ->
                        UiText(R.string.ar_status_point_selected, listOf("${selectedPointIndex!! + 1}"))
                    else -> UiText(R.string.ar_status_surface_found)
                }
            val snapshot =
                ArFrame(
                    points = points,
                    projectedPoints = clipPoints.map(::project),
                    target = target,
                    targetScreen = targetClipPoint?.let(::project),
                    tracking = cameraTracking,
                    status = status,
                    width = width,
                    height = height,
                    anchorsTracking = anchorsTracking,
                    selectedPointIndex = selectedPointIndex,
                    mode = mode,
                    clipPoints = clipPoints,
                    targetClipPoint = targetClipPoint,
                    areaClosed = areaClosed,
                )
            captureRequest.getAndSet(null)?.let { callback ->
                val captured = runCatching {
                    check(cameraTracking && anchorsTracking && selectedPointIndex == null) {
                        "Wait for tracking to recover before saving"
                    }
                    val pixels = ByteBuffer.allocateDirect(Math.multiplyExact(Math.multiplyExact(width, height), 4))
                    GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
                    check(GLES20.glGetError() == GLES20.GL_NO_ERROR) { "Could not capture the camera" }
                    val rgba = ByteArray(pixels.capacity())
                    pixels.rewind()
                    pixels.get(rgba)
                    Capture(snapshot, rgba)
                }
                main.post {
                    callback(if (!destroyed && sessionRunning && frameRevision == commandRevision.get()) captured
                        else Result.failure(IllegalStateException("Camera changed during capture")))
                }
            }
            pendingFrame.set(PendingFrame(frameRevision, snapshot))
            if (framePostPending.compareAndSet(false, true)) {
                main.post(deliverPendingFrame)
            }
        } catch (error: CameraNotAvailableException) {
            failRendering(
                R.string.ar_error_camera_unavailable,
                "The camera is unavailable",
                error,
            )
        } catch (error: Exception) {
            failRendering(
                R.string.ar_error_tracking_interrupted,
                "AR tracking was interrupted",
                error,
                resetSession = true,
            )
        }
    }

    private fun processCommands(frame: Frame, cameraTracking: Boolean) {
        val currentMode = mode
        if (commandMode != currentMode) {
            detachClearedAnchors()
            areaClosed = false
            commandMode = currentMode
        }
        while (true) {
            when (val command = commands.poll() ?: return) {
                Command.Clear -> {
                    detachClearedAnchors()
                    if (anchors.isNotEmpty()) {
                        clearedAnchors.addAll(anchors)
                        clearedAreaClosed = areaClosed
                        clearedMode = currentMode
                        anchors.clear()
                    }
                    selectedPointIndex = null
                    areaClosed = false
                    placementMessage = null
                }
                Command.RestoreCleared -> {
                    if (anchors.isEmpty() && clearedAnchors.isNotEmpty() && clearedMode == currentMode) {
                        anchors.addAll(clearedAnchors)
                        areaClosed = clearedAreaClosed
                        clearedAnchors.clear()
                        clearedAreaClosed = false
                        clearedMode = null
                        selectedPointIndex = null
                        placementMessage = null
                    }
                }
                Command.Undo -> {
                    detachClearedAnchors()
                    selectedPointIndex = null
                    if (currentMode == MeasurementMode.AREA && areaClosed) {
                        areaClosed = false
                    } else if (anchors.isNotEmpty()) {
                        anchors.removeAt(anchors.lastIndex).detach()
                    }
                }
                Command.CloseArea -> {
                    if (
                        currentMode == MeasurementMode.AREA &&
                            !areaClosed &&
                            anchors.size >= 3 &&
                            cameraTracking &&
                            anchors.all { it.trackingState == TrackingState.TRACKING } &&
                            selectedPointIndex == null
                    ) {
                        areaClosed = true
                        placementMessage = null
                    }
                }
                is Command.Select ->
                    if (command.index in anchors.indices) selectedPointIndex = command.index
                Command.CancelSelection -> selectedPointIndex = null
                is Command.Add -> {
                    if (
                        !cameraTracking ||
                            anchors.any { it.trackingState != TrackingState.TRACKING }
                    ) {
                        showPlacementMessage(UiText(R.string.ar_place_wait_tracking))
                        continue
                    }
                    val x = command.x ?: (width / 2f)
                    val y = command.y ?: (height / 2f)
                    if (x !in 0f..width.toFloat() || y !in 0f..height.toFloat()) continue
                    val hit = findHit(frame, x, y)
                    if (hit == null) {
                        showPlacementMessage(UiText(R.string.ar_place_no_surface))
                        continue
                    }
                    if (!hit.hitPose.toPoint().isFinite) continue
                    // Create first: a transient failure must not erase a completed measurement.
                    val anchor =
                        try {
                            hit.createAnchor()
                        } catch (_: NotTrackingException) {
                            showPlacementMessage(UiText(R.string.ar_place_surface_lost))
                            continue
                        } catch (_: ResourceExhaustedException) {
                            showPlacementMessage(UiText(R.string.ar_place_limit_reached))
                            continue
                        } catch (_: DeadlineExceededException) {
                            showPlacementMessage(UiText(R.string.ar_place_surface_changed))
                            continue
                        }
                    val replacingIndex = selectedPointIndex
                    if (replacingIndex != null && replacingIndex in anchors.indices) {
                        val previous = anchors.set(replacingIndex, anchor)
                        previous.detach()
                        selectedPointIndex = null
                        placementMessage = null
                        main.post { if (!destroyed && sessionRunning) onPointAdded?.invoke() }
                        continue
                    }
                    if (
                        (currentMode == MeasurementMode.AREA && areaClosed) ||
                            currentMode.maximumPoints?.let { anchors.size >= it } == true
                    )
                        detachAnchors()
                    if (anchors.size >= MAX_ANCHORS) {
                        anchor.detach()
                        showPlacementMessage(
                            UiText(R.string.ar_place_max_points, listOf(MAX_ANCHORS.toString()))
                        )
                        continue
                    }
                    anchors.add(anchor)
                    detachClearedAnchors()
                    placementMessage = null
                    main.post { if (!destroyed && sessionRunning) onPointAdded?.invoke() }
                }
            }
        }
    }

    /**
     * All hits have real estimated geometry; approximate Instant Placement is deliberately absent.
     */
    private fun findHit(frame: Frame, x: Float, y: Float): HitResult? =
        frame.hitTest(x, y).firstOrNull { hit ->
            if (hit.trackable.trackingState != TrackingState.TRACKING || !hit.distance.isFinite())
                return@firstOrNull false
            when (val trackable = hit.trackable) {
                is Plane ->
                    trackable.isPoseInPolygon(hit.hitPose) &&
                        isInFrontOfPlane(hit.hitPose, frame.camera.pose)
                is Point ->
                    trackable.orientationMode == Point.OrientationMode.ESTIMATED_SURFACE_NORMAL
                is DepthPoint -> true
                else -> false
            }
        }

    private fun isInFrontOfPlane(plane: Pose, camera: Pose): Boolean {
        plane.getTransformedAxis(1, 1f, planeNormal, 0)
        return (camera.tx() - plane.tx()) * planeNormal[0] +
            (camera.ty() - plane.ty()) * planeNormal[1] +
            (camera.tz() - plane.tz()) * planeNormal[2] > 0f
    }

    private fun project(point: ClipPoint?): ScreenPoint {
        val projected =
            point?.let { projectToViewport(it, width, height) } ?: return ScreenPoint(0f, 0f, false)
        return ScreenPoint(projected.x.toFloat(), projected.y.toFloat())
    }

    private fun detachClearedAnchors() {
        clearedAnchors.forEach { runCatching { it.detach() } }
        clearedAnchors.clear()
        clearedAreaClosed = false
        clearedMode = null
    }

    private fun detachAnchors() {
        detachClearedAnchors()
        anchors.forEach(Anchor::detach)
        anchors.clear()
        selectedPointIndex = null
        areaClosed = false
        placementMessage = null
    }

    private fun showPlacementMessage(message: UiText) {
        placementMessage = message
        placementMessageUntil = SystemClock.uptimeMillis() + 2_000L
    }

    private fun trackingMessage(camera: Camera): UiText =
        UiText(when (camera.trackingFailureReason) {
            TrackingFailureReason.INSUFFICIENT_LIGHT -> R.string.ar_tracking_light
            TrackingFailureReason.EXCESSIVE_MOTION -> R.string.ar_tracking_motion
            TrackingFailureReason.INSUFFICIENT_FEATURES -> R.string.ar_tracking_features
            TrackingFailureReason.CAMERA_UNAVAILABLE -> R.string.ar_tracking_camera_busy
            TrackingFailureReason.BAD_STATE -> R.string.ar_tracking_bad_state
            else -> R.string.ar_status_find_surface
        })

    private fun failRendering(
        message: Int,
        logMessage: String,
        error: Exception,
        resetSession: Boolean = false,
    ) {
        Log.e(TAG, logMessage, error)
        if (!errorPending.compareAndSet(false, true)) return
        // A fatal session cannot recover by resuming. Invalidate its world coordinates while still
        // on the GL thread, then close it only after rendering has stopped. Camera contention uses
        // the non-resetting path so temporarily switching apps preserves the measurement.
        if (resetSession) {
            detachClearedAnchors()
            anchors.forEach { runCatching { it.detach() } }
            anchors.clear()
            selectedPointIndex = null
            areaClosed = false
            commands.clear()
        }
        main.post {
            if (!destroyed) {
                stopSession()
                if (resetSession) {
                    val closing = session
                    session = null
                    lastPublished = ArFrame()
                    if (closing != null)
                        thread(name = "arcore-close") {
                            runCatching { closing.close() }
                                .onFailure { Log.w(TAG, "Unable to close a failed AR session", it) }
                        }
                }
                reportError(message)
            }
        }
    }

    private fun publishUnavailable(message: Int) {
        lastPublished =
            lastPublished.copy(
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

    private fun reportError(message: Int) {
        publishUnavailable(message)
        onError?.invoke(UiText(message))
    }

    private fun checkMainThread() =
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "AR lifecycle methods must be called on the main thread"
        }

    private fun Pose.toPoint() = Point3D(tx().toDouble(), ty().toDouble(), tz().toDouble())

    private sealed interface Command {
        data class Add(val x: Float?, val y: Float?) : Command

        data class Select(val index: Int) : Command

        data object CancelSelection : Command

        data object Undo : Command

        data object Clear : Command

        data object RestoreCleared : Command

        data object CloseArea : Command
    }

    private data class PendingFrame(val revision: Long, val snapshot: ArFrame)

    private companion object {
        const val TAG = "ArRuler"
        const val MAX_AVAILABILITY_CHECKS = 40
        const val MAX_ANCHORS = 128
    }
}
