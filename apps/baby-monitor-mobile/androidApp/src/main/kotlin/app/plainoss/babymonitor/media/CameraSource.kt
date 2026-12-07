package app.plainoss.babymonitor.media

import android.content.Context
import android.os.SystemClock
import android.util.Log
import org.webrtc.CapturerObserver
import org.webrtc.EglBase
import org.webrtc.JavaI420Buffer
import org.webrtc.PeerConnectionFactory
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoFrame
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * The nursery camera as one shared WebRTC video track. Reference-counted: every watching parent (and the local
 * preview) holds a reference; the camera runs only while someone does. Calls must come from one thread.
 */
class CameraSource(
    private val context: Context,
    private val factory: PeerConnectionFactory,
    private val eglContext: EglBase.Context,
    private val camera: NurseryCamera,
) {
    private var refs = 0
    private var capturer: VideoCapturer? = null
    private var helper: SurfaceTextureHelper? = null
    private var source: VideoSource? = null
    private var track: VideoTrack? = null

    fun acquire(): VideoTrack? {
        if (refs++ > 0) return track
        return try {
            val src = factory.createVideoSource(false)
            val h = SurfaceTextureHelper.create("bm-camera", eglContext)
            val cap = createCapturer()
            cap.initialize(h, context, src.capturerObserver)
            cap.startCapture(WIDTH, HEIGHT, FPS)
            source = src; helper = h; capturer = cap
            factory.createVideoTrack("bm-video", src).also { track = it }
        } catch (e: Exception) {
            Log.e(TAG, "camera failed", e)
            refs--
            teardown()
            null
        }
    }

    fun release() {
        if (refs == 0) return
        if (--refs == 0) teardown()
    }

    val running: Boolean get() = refs > 0

    private fun teardown() {
        runCatching { capturer?.stopCapture() }
        capturer?.dispose(); capturer = null
        track?.dispose(); track = null
        source?.dispose(); source = null
        helper?.dispose(); helper = null
    }

    /** The chosen phone camera (front or back, with the flashlight), or a test pattern on devices without one. */
    private fun createCapturer(): VideoCapturer =
        camera.createCapturer() ?: TestPatternCapturer().also { Log.i(TAG, "no camera; sending a test pattern") }

    companion object {
        private const val TAG = "CameraSource"
        const val WIDTH = 640
        const val HEIGHT = 480
        const val FPS = 15
    }
}

/**
 * A moving colour-bar pattern for devices without a camera (emulators, tests), so the video path can be exercised
 * end to end.
 */
class TestPatternCapturer : VideoCapturer {
    private var observer: CapturerObserver? = null
    private var timer: ScheduledExecutorService? = null
    private var frameIndex = 0

    override fun initialize(helper: SurfaceTextureHelper?, context: Context?, observer: CapturerObserver) {
        this.observer = observer
    }

    override fun startCapture(width: Int, height: Int, fps: Int) {
        observer?.onCapturerStarted(true)
        timer = Executors.newSingleThreadScheduledExecutor { Thread(it, "bm-test-pattern") }.apply {
            scheduleWithFixedDelay({ emit(width, height) }, 0, 1000L / fps.coerceAtLeast(1), TimeUnit.MILLISECONDS)
        }
    }

    private fun emit(width: Int, height: Int) {
        val buffer = JavaI420Buffer.allocate(width, height)
        val shift = frameIndex++ * 4
        val y = buffer.dataY
        for (row in 0 until height) for (col in 0 until width) {
            y.put(row * buffer.strideY + col, ((((col + shift) / 40) % 8) * 32 + 16).toByte())
        }
        val u = buffer.dataU
        val v = buffer.dataV
        for (row in 0 until (height + 1) / 2) for (col in 0 until (width + 1) / 2) {
            val band = ((col * 2 + shift) / 80) % 4
            u.put(row * buffer.strideU + col, (64 + band * 40).toByte())
            v.put(row * buffer.strideV + col, (200 - band * 40).toByte())
        }
        val frame = VideoFrame(buffer, 0, SystemClock.elapsedRealtimeNanos())
        observer?.onFrameCaptured(frame)
        frame.release()
    }

    override fun stopCapture() {
        val t = timer ?: return
        timer = null
        t.shutdownNow()
        t.awaitTermination(1, TimeUnit.SECONDS)
        observer?.onCapturerStopped()
    }

    override fun changeCaptureFormat(width: Int, height: Int, fps: Int) = Unit
    override fun dispose() = stopCapture()
    override fun isScreencast(): Boolean = false
}
