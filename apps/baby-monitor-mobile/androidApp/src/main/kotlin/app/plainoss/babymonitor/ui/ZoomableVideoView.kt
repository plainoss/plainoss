package app.plainoss.babymonitor.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.TextureView
import android.widget.FrameLayout
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/**
 * WebRTC video that always shows the whole picture (black bars, never cropped, whatever the phone's or the camera's
 * orientation), and lets the parent pinch to zoom in, drag to look around, and double-tap to go back.
 *
 * A TextureView rather than a SurfaceView, because only a TextureView can be scaled and clipped like a normal view.
 */
@SuppressLint("ViewConstructor")
class ZoomableVideoView(context: Context, eglContext: EglBase.Context, mirror: Boolean) : FrameLayout(context), VideoSink {
    private val main = Handler(Looper.getMainLooper())
    private val renderer = EglRenderer("bm-video")
    private val texture = TextureView(context)
    @Volatile private var frameW = 0
    @Volatile private var frameH = 0
    private var zoom = 1f
    var onZoomChange: ((Float) -> Unit)? = null

    init {
        setBackgroundColor(Color.BLACK)
        clipChildren = true
        renderer.init(eglContext, EglBase.CONFIG_PLAIN, GlRectDrawer())
        renderer.setMirror(mirror)
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                renderer.createEglSurface(surface)
            }
            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                val done = CountDownLatch(1)
                renderer.releaseEglSurface { done.countDown() }
                done.await(1, TimeUnit.SECONDS)
                return true
            }
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
        }
        addView(texture, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** Called on WebRTC's thread for every frame. */
    override fun onFrame(frame: VideoFrame) {
        val w = frame.rotatedWidth
        val h = frame.rotatedHeight
        if (w != frameW || h != frameH) {
            frameW = w
            frameH = h
            main.post { requestLayout() }
        }
        renderer.onFrame(frame)
    }

    fun release() {
        main.removeCallbacksAndMessages(null)
        renderer.release()
    }

    // ---------- layout: fit the video, centred ----------

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val w = right - left
        val h = bottom - top
        var vw = w
        var vh = h
        if (frameW > 0 && frameH > 0 && w > 0 && h > 0) {
            val scale = min(w.toFloat() / frameW, h.toFloat() / frameH)
            vw = (frameW * scale).toInt()
            vh = (frameH * scale).toInt()
        }
        val l = (w - vw) / 2
        val t = (h - vh) / 2
        texture.measure(MeasureSpec.makeMeasureSpec(vw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(vh, MeasureSpec.EXACTLY))
        texture.layout(l, t, l + vw, t + vh)
        clampPan()
    }

    // ---------- zoom and pan ----------

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            setZoom(zoom * detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
    })

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (zoom <= 1f) return false
            texture.translationX -= dx
            texture.translationY -= dy
            clampPan()
            return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (zoom > 1f) setZoom(1f, e.x, e.y) else setZoom(DOUBLE_TAP_ZOOM, e.x, e.y)
            return true
        }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestures.onTouchEvent(event)
        // While zoomed (or pinching), keep the drag here instead of scrolling the screen.
        parent?.requestDisallowInterceptTouchEvent(zoom > 1f || event.pointerCount > 1)
        return true
    }

    /** Zooms around the view's center to [target] (used by the 1× / Reset view pill). */
    fun setZoomCenter(target: Float) {
        setZoom(target, width / 2f, height / 2f)
    }

    /** Zooms around ([fx], [fy]) in this view's coordinates, keeping that point under the fingers. */
    private fun setZoom(target: Float, fx: Float, fy: Float) {
        val z = target.coerceIn(1f, MAX_ZOOM)
        val factor = z / zoom
        val cx = texture.left + texture.width / 2f
        val cy = texture.top + texture.height / 2f
        // The point under the fingers moves away from the view centre by `factor`; shift back to compensate.
        texture.translationX = (texture.translationX - (fx - cx)) * factor + (fx - cx)
        texture.translationY = (texture.translationY - (fy - cy)) * factor + (fy - cy)
        zoom = z
        texture.scaleX = z
        texture.scaleY = z
        clampPan()
        onZoomChange?.invoke(zoom)
    }

    /** No black gaps from panning past the picture's edges. */
    private fun clampPan() {
        val maxX = max(0f, (texture.width * zoom - width) / 2f)
        val maxY = max(0f, (texture.height * zoom - height) / 2f)
        texture.translationX = texture.translationX.coerceIn(-maxX, maxX)
        texture.translationY = texture.translationY.coerceIn(-maxY, maxY)
        if (zoom <= 1f) {
            texture.translationX = 0f
            texture.translationY = 0f
        }
    }

    private companion object {
        const val MAX_ZOOM = 5f
        const val DOUBLE_TAP_ZOOM = 2.5f
    }
}
