package app.plainoss.speedometer.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.hypot

/**
 * Root view of a Float overlay window. With [gestures] on (the collapsed widget) it owns
 * every touch and reports drag / tap / long-press in screen coordinates, so moving the
 * window under the finger never feeds back into the gesture. With [gestures] off (card,
 * style panel) touches go to the Compose content. Touches outside the window
 * (FLAG_WATCH_OUTSIDE_TOUCH) are reported as [Listener.onOutside].
 */
@SuppressLint("ViewConstructor")
internal class FloatTouchLayout(context: Context) : FrameLayout(context) {
    interface Listener {
        fun onDown() {}
        fun onDragStart() {}
        fun onDrag(dx: Float, dy: Float) {}
        fun onDragEnd(vx: Float, vy: Float) {}
        fun onTap() {}
        fun onLongPress() {}
        fun onOutside() {}
        fun onConfigChanged() {}
    }

    var listener: Listener? = null
    var gestures: Boolean = false

    private val config = ViewConfiguration.get(context)
    private val slop = config.scaledTouchSlop.toFloat()
    private var downX = 0f
    private var downY = 0f
    private var tracking = false
    private var dragging = false
    private var longPressed = false
    private var velocity: VelocityTracker? = null
    private val longPress = Runnable {
        if (tracking && !dragging) {
            longPressed = true
            listener?.onLongPress()
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            listener?.onOutside()
            return true
        }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) listener?.onDown()
        if (!gestures && !tracking) return super.dispatchTouchEvent(ev)
        handle(ev)
        return true
    }

    private fun track(ev: MotionEvent) {
        val copy = MotionEvent.obtain(ev)
        copy.setLocation(ev.rawX, ev.rawY)
        velocity?.addMovement(copy)
        copy.recycle()
    }

    private fun handle(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                tracking = true
                dragging = false
                longPressed = false
                velocity?.recycle()
                velocity = VelocityTracker.obtain()
                track(ev)
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tracking) return
                track(ev)
                val dx = ev.rawX - downX
                val dy = ev.rawY - downY
                if (!dragging && hypot(dx, dy) > slop) {
                    dragging = true
                    removeCallbacks(longPress)
                    listener?.onDragStart()
                }
                if (dragging) listener?.onDrag(dx, dy)
            }
            MotionEvent.ACTION_UP -> {
                if (!tracking) return
                track(ev)
                removeCallbacks(longPress)
                if (dragging) {
                    val v = velocity
                    v?.computeCurrentVelocity(1000, config.scaledMaximumFlingVelocity.toFloat())
                    listener?.onDragEnd(v?.xVelocity ?: 0f, v?.yVelocity ?: 0f)
                } else if (!longPressed) {
                    performClick()
                }
                reset()
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                if (dragging) listener?.onDragEnd(0f, 0f)
                reset()
            }
        }
    }

    private fun reset() {
        tracking = false
        dragging = false
        velocity?.recycle()
        velocity = null
    }

    override fun performClick(): Boolean {
        super.performClick()
        listener?.onTap()
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Keep the system back gesture from stealing drags that start near the screen edge.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        listener?.onConfigChanged()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPress)
        reset()
        super.onDetachedFromWindow()
    }
}
