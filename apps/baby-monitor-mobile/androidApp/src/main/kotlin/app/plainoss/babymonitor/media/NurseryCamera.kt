package app.plainoss.babymonitor.media

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.SensorManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.OrientationEventListener
import android.view.Surface
import android.view.WindowManager
import app.plainoss.babymonitor.platform.CameraInfo
import org.webrtc.CapturerObserver
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoFrame
import kotlin.math.abs

/**
 * The nursery camera for WebRTC, on Camera2 directly (WebRTC's own capturer can't use the flashlight while it films):
 * front or back, the flashlight on demand, and a frame-rate range that lets auto exposure slow down in a dark room.
 *
 * Also owns the flashlight while the camera is off (CameraManager torch mode). Every call must come from the same
 * thread as the rest of the WebRTC media code; camera callbacks arrive on the SurfaceTextureHelper's thread.
 */
class NurseryCamera(private val context: Context) {
    private val manager = context.getSystemService(CameraManager::class.java)
    private val ids: Map<Int, String> by lazy {
        val out = mutableMapOf<Int, String>()
        for (id in runCatching { manager.cameraIdList.toList() }.getOrDefault(emptyList())) {
            val facing = runCatching { manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) }.getOrNull() ?: continue
            if (facing !in out) out[facing] = id // the first one per side is the main wide camera
        }
        out
    }
    private val backId get() = ids[CameraMetadata.LENS_FACING_BACK]
    private val frontId get() = ids[CameraMetadata.LENS_FACING_FRONT]

    val info: CameraInfo by lazy {
        CameraInfo(
            hasBack = backId != null,
            hasFront = frontId != null,
            hasTorch = backId?.let { runCatching { manager.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) }.getOrNull() } == true,
        )
    }

    var front = false
        private set
    var torch = false
        private set
    private var capturer: Capturer? = null

    /** A WebRTC capturer for the chosen side; null without any camera. */
    fun createCapturer(): VideoCapturer? {
        if (ids.isEmpty()) return null
        return Capturer().also { capturer = it }
    }

    fun setFront(front: Boolean) {
        this.front = front && frontId != null || backId == null
        capturer?.reopen()
    }

    fun setTorch(on: Boolean) {
        torch = on && info.hasTorch
        val c = capturer
        if (c != null && c.filmingWith == backId) c.updateRequest() else systemTorch(torch)
    }

    /** The flashlight through the system while our camera doesn't hold the back camera. */
    private fun systemTorch(on: Boolean) {
        val id = backId ?: return
        try {
            manager.setTorchMode(id, on)
        } catch (e: Exception) {
            Log.w(TAG, "torch: ${e.message}")
        }
    }

    private fun currentId(): String? = if (front) frontId ?: backId else backId ?: frontId

    inner class Capturer : VideoCapturer {
        private var helper: SurfaceTextureHelper? = null
        private var observer: CapturerObserver? = null
        private var handler: Handler? = null
        private var device: CameraDevice? = null
        private var session: CameraCaptureSession? = null
        private var surface: Surface? = null
        private var size = Size(CameraSource.WIDTH, CameraSource.HEIGHT)
        private var fps = CameraSource.FPS
        private var started = false
        @Volatile var filmingWith: String? = null
            private set
        private var sensorOrientation = 90
        private var isFront = false
        /** Physical clockwise rotation (0/90/180/270) from the accelerometer; null until a non-flat reading arrives. */
        @Volatile private var sensorDeviceOrientation: Int? = null
        private val orientationListener = object : OrientationEventListener(context, SensorManager.SENSOR_DELAY_NORMAL) {
            override fun onOrientationChanged(orientation: Int) {
                val next = snapDeviceOrientation(orientation, sensorDeviceOrientation)
                if (next != null) sensorDeviceOrientation = next
            }
        }

        override fun initialize(helper: SurfaceTextureHelper, context: Context, observer: CapturerObserver) {
            this.helper = helper
            this.observer = observer
            this.handler = helper.handler
        }

        override fun startCapture(width: Int, height: Int, framerate: Int) {
            size = Size(width, height)
            fps = framerate
            started = true
            sensorDeviceOrientation = null
            if (orientationListener.canDetectOrientation()) orientationListener.enable()
            handler?.post { open() }
        }

        override fun stopCapture() {
            if (!started) return
            started = false
            orientationListener.disable()
            val h = handler ?: return
            val done = java.util.concurrent.CountDownLatch(1)
            h.post {
                close()
                helper?.stopListening()
                observer?.onCapturerStopped()
                done.countDown()
            }
            done.await(2, java.util.concurrent.TimeUnit.SECONDS)
            if (capturer === this) capturer = null
            // The camera no longer holds the flashlight: hand it to the system torch if it's still wanted.
            if (torch) systemTorch(true)
        }

        fun reopen() {
            if (!started) return
            handler?.post {
                close()
                open()
            }
        }

        fun updateRequest() {
            handler?.post { repeat() }
        }

        @SuppressLint("MissingPermission")
        private fun open() {
            val id = currentId() ?: return
            val chars = try { manager.getCameraCharacteristics(id) } catch (e: Exception) { Log.e(TAG, "characteristics", e); return }
            sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            isFront = chars.get(CameraCharacteristics.LENS_FACING) == CameraMetadata.LENS_FACING_FRONT
            val sizes = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(SurfaceTexture::class.java).orEmpty()
            val target = size.width * size.height
            val chosen = sizes.filter { it.width * 3 == it.height * 4 }.ifEmpty { sizes.toList() }
                .minByOrNull { abs(it.width * it.height - target) } ?: size
            // Our own torch mode would block opening the back camera on some phones; the request takes over.
            if (id == backId) systemTorch(false)
            val h = helper ?: return
            h.setTextureSize(chosen.width, chosen.height)
            surface = Surface(h.surfaceTexture)
            h.startListening(::onFrame)
            try {
                manager.openCamera(id, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (!started) { camera.close(); return }
                        device = camera
                        filmingWith = id
                        createSession(camera)
                    }
                    override fun onDisconnected(camera: CameraDevice) { camera.close(); device = null; filmingWith = null }
                    override fun onError(camera: CameraDevice, error: Int) {
                        Log.w(TAG, "camera error $error")
                        camera.close(); device = null; filmingWith = null
                        observer?.onCapturerStarted(false)
                    }
                }, handler)
            } catch (e: Exception) {
                Log.e(TAG, "openCamera", e)
                observer?.onCapturerStarted(false)
            }
        }

        @Suppress("DEPRECATION")
        private fun createSession(camera: CameraDevice) {
            val s = surface ?: return
            try {
                camera.createCaptureSession(listOf(s), object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        this@Capturer.session = session
                        repeat()
                        observer?.onCapturerStarted(true)
                    }
                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        Log.w(TAG, "session configure failed")
                        observer?.onCapturerStarted(false)
                    }
                }, handler)
            } catch (e: CameraAccessException) {
                Log.e(TAG, "createCaptureSession", e)
            }
        }

        private fun repeat() {
            val camera = device ?: return
            val s = session ?: return
            val target = surface ?: return
            try {
                val chars = manager.getCameraCharacteristics(camera.id)
                val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                    addTarget(target)
                    set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
                    set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
                    lowLightRange(chars)?.let { set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
                    val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
                    if (afModes?.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO) == true) {
                        set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                    }
                    val torchHere = torch && camera.id == backId
                    set(CaptureRequest.FLASH_MODE, if (torchHere) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF)
                }.build()
                s.setRepeatingRequest(request, null, handler)
            } catch (e: Exception) {
                Log.e(TAG, "repeating request", e)
            }
            // Filming with the front camera: the back flashlight can still light the room on most phones.
            if (camera.id != backId) systemTorch(torch)
        }

        /** The widest range up to our frame rate with the lowest minimum: long exposures in the dark. */
        private fun lowLightRange(chars: CameraCharacteristics): Range<Int>? =
            chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                ?.filter { it.upper in fps..30 }
                ?.minWithOrNull(compareBy<Range<Int>> { it.upper }.thenBy { it.lower })

        private fun onFrame(frame: VideoFrame) {
            val rotation = frameRotation(sensorOrientation, isFront, currentDeviceOrientationCw())
            val tb = frame.buffer as VideoFrame.TextureBuffer
            // Camera2 bakes sensor orientation (and front-camera mirroring) into SurfaceTexture's transform matrix.
            // Undo both here (matching WebRTC's Camera2Session) so the encoded texture keeps the sensor's aspect ratio
            // and WebRTC applies the live device rotation via VideoFrame.rotation.
            val m = Matrix().apply {
                preTranslate(0.5f, 0.5f)
                if (isFront) preScale(-1f, 1f)
                preRotate(-sensorOrientation.toFloat())
                preTranslate(-0.5f, -0.5f)
            }
            val buffer = tb.applyTransformMatrix(m, tb.width, tb.height)
            val out = VideoFrame(buffer, rotation, frame.timestampNs)
            observer?.onFrameCaptured(out)
            out.release()
        }

        private fun currentDeviceOrientationCw(): Int = sensorDeviceOrientation ?: displayOrientationCw()

        @Suppress("DEPRECATION")
        private fun displayOrientationCw(): Int =
            displayRotationToCw(context.getSystemService(WindowManager::class.java).defaultDisplay.rotation)

        private fun close() {
            runCatching { session?.close() }
            session = null
            runCatching { device?.close() }
            device = null
            filmingWith = null
            helper?.stopListening()
            surface?.release()
            surface = null
        }

        override fun changeCaptureFormat(width: Int, height: Int, framerate: Int) = Unit
        override fun dispose() = stopCapture()
        override fun isScreencast(): Boolean = false
    }

    private companion object {
        const val TAG = "NurseryCamera"
    }
}

/**
 * Snaps an [OrientationEventListener] reading (0–359° clockwise from natural upright, or -1 when flat)
 * to the nearest cardinal angle (0, 90, 180, 270) with hysteresis so a phone propped near 45° doesn't flap.
 */
internal fun snapDeviceOrientation(rawDegrees: Int, current: Int?, hysteresisDeg: Int = 15): Int? {
    if (rawDegrees == OrientationEventListener.ORIENTATION_UNKNOWN || rawDegrees < 0) return current
    val normalized = rawDegrees % 360
    if (current != null) {
        val delta = abs(normalized - current).let { minOf(it, 360 - it) }
        if (delta < 45 + hysteresisDeg) return current
    }
    return ((normalized + 45) / 90 * 90) % 360
}

/**
 * Clockwise rotation for WebRTC's [VideoFrame] given the camera's [sensorOrientation], facing, and the phone's
 * clockwise [deviceOrientationCw] (0, 90, 180, 270) from its natural orientation.
 */
internal fun frameRotation(sensorOrientation: Int, isFront: Boolean, deviceOrientationCw: Int): Int =
    if (isFront) (sensorOrientation - deviceOrientationCw + 360) % 360
    else (sensorOrientation + deviceOrientationCw) % 360

/** Converts [Surface.ROTATION_0]..[Surface.ROTATION_270] (CCW) into clockwise device orientation degrees. */
internal fun displayRotationToCw(surfaceRotation: Int): Int = when (surfaceRotation) {
    Surface.ROTATION_90 -> 270
    Surface.ROTATION_180 -> 180
    Surface.ROTATION_270 -> 90
    else -> 0
}
