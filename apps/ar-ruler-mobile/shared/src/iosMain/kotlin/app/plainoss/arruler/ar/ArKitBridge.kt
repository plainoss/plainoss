package app.plainoss.arruler.ar

import platform.UIKit.UIImage
import platform.UIKit.UIView

/**
 * The ARKit calls the iOS app makes for [ArKitSession], implemented in Swift by the host app
 * (`iosApp/ArRuler/ARKitCameraBridge.swift`). Everything runs on the main thread. Screen coordinates
 * are the camera view's physical pixels, like [ArFrame]; world coordinates are ARKit meters.
 *
 * Swift owns only ARKit objects: the view, the session, raycasts and anchors. Measurement state,
 * point editing and status messages stay in Kotlin, the same as on Android.
 */
interface ArKitBridge {
    /** False on devices and simulators without ARKit world tracking. */
    val isSupported: Boolean

    /** The camera view; the same view every call. */
    fun cameraView(): UIView

    /** Starts or resumes tracking. [reset] discards tracking and every anchor first. */
    fun run(listener: ArKitListener, reset: Boolean)

    fun pause()

    /** The real surface (a detected plane or an estimated one) at [x], [y], or null. */
    fun raycast(x: Float, y: Float): ArKitPoint?

    /** Anchors a world point and returns the anchor's ID, or null if ARKit cannot add it now. */
    fun addAnchor(point: ArKitPoint): String?

    fun removeAnchor(id: String)

    /** The camera view as rendered now as a UIImage, or null if it cannot be captured. */
    fun snapshot(): UIImage?
}

/** What the Swift bridge reports, on the main thread. */
interface ArKitListener {
    fun onFrame(frame: ArKitFrame)

    /** The session stopped with an error and must be reset before it runs again. */
    fun onSessionFailed(failure: ArKitFailure)

    /** The camera was taken away (another app, Split View, a call) or given back. */
    fun onInterruption(interrupted: Boolean)
}

class ArKitPoint(val x: Double, val y: Double, val z: Double)

enum class ArKitTracking {
    NORMAL,
    INITIALIZING,
    RELOCALIZING,
    EXCESSIVE_MOTION,
    INSUFFICIENT_FEATURES,
    NOT_AVAILABLE,
}

enum class ArKitFailure {
    UNSUPPORTED,
    CAMERA_UNAUTHORIZED,
    CAMERA_UNAVAILABLE,
    OTHER,
}

/**
 * One camera frame: tracking state, the reusable 16-element column-major view-projection matrix
 * for the camera view in its current orientation (OpenGL clip space), the view size in physical
 * pixels, and the current world position of every anchor by ID.
 */
class ArKitFrame(
    val tracking: ArKitTracking,
    val viewProjection: FloatArray,
    val width: Int,
    val height: Int,
    val anchors: Map<String, ArKitPoint>,
)
