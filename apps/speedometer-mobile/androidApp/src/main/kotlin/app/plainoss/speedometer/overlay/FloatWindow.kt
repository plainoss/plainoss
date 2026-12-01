package app.plainoss.speedometer.overlay

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import android.view.ContextThemeWrapper
import app.plainoss.speedometer.MainActivity
import app.plainoss.speedometer.R
import app.plainoss.speedometer.data.AppSettings
import app.plainoss.speedometer.service.TripService
import app.plainoss.speedometer.speedometerApp
import app.plainoss.speedometer.ui.float.FLOAT_CLOSE_WINDOW_DP
import app.plainoss.speedometer.ui.float.FloatCloseOverlay
import app.plainoss.speedometer.ui.float.FloatMode
import app.plainoss.speedometer.ui.float.FloatOverlay
import app.plainoss.speedometer.ui.float.FloatOverlayActions
import app.plainoss.speedometer.ui.float.FloatStyle
import app.plainoss.speedometer.ui.float.FloatStylePanel
import app.plainoss.speedometer.ui.float.FloatUiState
import app.plainoss.speedometer.ui.float.floatWindowSizeDp
import app.plainoss.speedometer.ui.theme.SpeedTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The Float overlay windows of one [TripService] run:
 * - the widget window (widget, or the mini card after a tap): dragged with the finger,
 *   springs to the nearest side edge, rests anchored to that edge so size changes grow
 *   inwards, and remembers its place as fractions of the usable screen;
 * - the close target (×) at the bottom, only while dragging, not touchable;
 * - the Float style panel (long-press), at the bottom.
 *
 * All windows are TYPE_APPLICATION_OVERLAY, never focusable, and sized to their content so
 * the rest of the screen stays fully usable. Main thread only.
 */
@SuppressLint("RtlHardcoded") // Physical screen sides: Float rests against the glass edge, not the text direction.
internal class FloatWindow(
    private val service: TripService,
    private val onCloseRequested: () -> Unit,
) {
    private val session = service.speedometerApp.session
    private val context: Context = overlayContext(service)
    private val wm: WindowManager = context.getSystemService(WindowManager::class.java)
    private val scope = service.lifecycleScope
    val ui = FloatUiState()

    private val root = FloatTouchLayout(context)
    private val params = overlayParams(touchable = true)
    private var closeRoot: FloatTouchLayout? = null
    private val closeParams = overlayParams(touchable = false)
    private var styleRoot: FloatTouchLayout? = null
    private val styleParams = overlayParams(touchable = true)

    private var fractions = FloatFractions.of(session.app.value.floatX, session.app.value.floatY)

    /** Top of the collapsed widget, the card's anchor. */
    private var widgetTop = 0
    private var added = false
    private var hidden = false
    private var dragging = false
    private var dragOrigin = FloatPoint(0, 0)
    private var position = FloatPoint(0, 0)
    private var anim: Job? = null
    private var collapseJob: Job? = null
    private var removeCloseJob: Job? = null
    private var styleClosedAtMs = 0L

    /** At rest against a side edge (false while dragged or springing). */
    private var resting = true

    private val density get() = context.resources.displayMetrics.density
    private fun px(dp: Float) = (dp * density).roundToInt()

    private val actions = object : FloatOverlayActions {
        override fun expand() = this@FloatWindow.expand()
        override fun openStyle() = this@FloatWindow.openStyle()
        override fun close() = onCloseRequested()
        override fun openApp() {
            collapse()
            try {
                context.startActivity(
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                )
            } catch (_: ActivityNotFoundException) {
                // Our own activity; cannot be missing.
            }
        }
    }

    init {
        root.setViewTreeLifecycleOwner(service)
        root.setViewTreeSavedStateRegistryOwner(service)
        root.gestures = true
        root.listener = object : FloatTouchLayout.Listener {
            override fun onDown() {
                anim?.cancel()
                if (ui.mode == FloatMode.Card) scheduleCollapse()
            }
            override fun onDragStart() = dragStart()
            override fun onDrag(dx: Float, dy: Float) = drag(dx, dy)
            override fun onDragEnd(vx: Float, vy: Float) = dragEnd(vx, vy)
            override fun onTap() {
                if (!resting) {
                    // Caught mid-snap: finish settling instead of opening the card.
                    snapFrom(0f, 0f)
                    return
                }
                if (SystemClock.uptimeMillis() - styleClosedAtMs < TAP_AFTER_STYLE_MS) return
                expand()
            }
            override fun onLongPress() {
                if (!resting) snapFrom(0f, 0f)
                root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                openStyle()
            }
            override fun onOutside() {
                if (ui.mode == FloatMode.Card) collapse()
            }
            override fun onConfigChanged() {
                root.post(relayout)
            }
        }
        root.addView(
            ComposeView(context).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent {
                    val state by session.state.collectAsStateWithLifecycle()
                    val app by session.app.collectAsStateWithLifecycle()
                    FloatOverlay(state, app, ui, actions)
                }
            },
        )
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) onSizeChanged(r - l, b - t)
        }
        params.title = context.getString(R.string.float_window_title)
    }

    /** Adds the widget window; false when Android refuses (permission revoked meanwhile). */
    fun open(): Boolean {
        val (w, h) = expectedWidgetSize()
        placeResting(w, h)
        displays?.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        return add()
    }

    private val displays: DisplayManager? = context.getSystemService(DisplayManager::class.java)

    /** Rotation and fold changes: re-place from the saved fractions once the new metrics apply. */
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) return
            root.removeCallbacks(relayout)
            root.post(relayout)
            root.postDelayed(relayout, RELAYOUT_SETTLE_MS)
        }
    }
    private val relayout = Runnable { onDisplayChanged() }

    /** Hides Float while the app itself is on screen (it shows the speed already). */
    fun setHidden(value: Boolean) {
        if (hidden == value) return
        hidden = value
        if (value) {
            anim?.cancel()
            collapse()
            closeStyle()
            removeCloseTarget()
            remove(root)
            added = false
        } else {
            ui.closing = false
            val (w, h) = expectedWidgetSize()
            placeResting(w, h)
            add()
        }
    }

    /** Removes every window. Safe to call twice. */
    fun close() {
        displays?.unregisterDisplayListener(displayListener)
        root.removeCallbacks(relayout)
        anim?.cancel()
        collapseJob?.cancel()
        removeCloseJob?.cancel()
        closeStyle()
        removeCloseTarget()
        remove(root)
        added = false
    }

    private fun add(): Boolean {
        if (added || hidden) return true
        return try {
            wm.addView(root, params)
            added = true
            true
        } catch (_: WindowManager.BadTokenException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    private fun remove(view: View) {
        if (view.parent == null && !view.isAttachedToWindow) return
        try {
            wm.removeViewImmediate(view)
        } catch (_: IllegalArgumentException) {
            // Not attached.
        }
    }

    private fun update(view: View, lp: WindowManager.LayoutParams) {
        if (!view.isAttachedToWindow) return
        try {
            wm.updateViewLayout(view, lp)
        } catch (_: IllegalArgumentException) {
            // Removed meanwhile.
        }
    }

    // ---- geometry ----

    private class Metrics(val display: Area, val usable: Area)

    private fun metrics(): Metrics {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val m = wm.currentWindowMetrics
            val b = m.bounds
            val i = m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            return Metrics(
                Area(b.left, b.top, b.right, b.bottom),
                Area(b.left + i.left, b.top + i.top, b.right - i.right, b.bottom - i.bottom),
            )
        }
        val size = Point()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealSize(size)
        val display = Area(0, 0, size.x, size.y)
        val insets = ViewCompat.getRootWindowInsets(root)
            ?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val (l, t, r, b) = if (insets != null && (insets.top > 0 || insets.bottom > 0 || insets.left > 0 || insets.right > 0)) {
            listOf(insets.left, insets.top, insets.right, insets.bottom)
        } else {
            // Typical bars when the overlay gets no insets (older Android).
            val landscape = size.x > size.y
            listOf(0, px(24f), if (landscape) px(48f) else 0, if (landscape) 0 else px(48f))
        }
        return Metrics(display, Area(l, t, size.x - r, size.y - b))
    }

    private val margin get() = px(EDGE_MARGIN_DP)

    private fun expectedWidgetSize(): Pair<Int, Int> {
        val app = session.app.value
        val (w, h) = floatWindowSizeDp(app.floatShape, app.floatSize)
        return px(w) to px(h)
    }

    private fun currentSize(): Pair<Int, Int> =
        if (root.width > 0 && root.height > 0) root.width to root.height else expectedWidgetSize()

    /** Rests on the side edge: anchored by gravity, so content size changes grow inwards. */
    private fun placeResting(w: Int, h: Int) {
        val m = metrics()
        val side = fractions.side
        ui.anchorEnd = side == FloatSide.Right
        val y = if (ui.mode == FloatMode.Card) {
            FloatGeometry.clampY(widgetTop, h, m.usable, margin)
        } else {
            FloatGeometry.place(fractions, w, h, m.usable, margin).y.also { widgetTop = it }
        }
        params.gravity = Gravity.TOP or if (side == FloatSide.Left) Gravity.LEFT else Gravity.RIGHT
        params.x = when (side) {
            FloatSide.Left -> m.usable.left - m.display.left + margin
            FloatSide.Right -> m.display.right - m.usable.right + margin
        }
        params.y = y - m.display.top
        position = FloatPoint(FloatGeometry.restingX(side, w, m.usable, margin), y)
        resting = true
        update(root, params)
    }

    /** Free placement in absolute display coordinates (drag and snap animation). */
    private fun placeAbsolute(point: FloatPoint) {
        val m = metrics()
        position = point
        resting = false
        params.gravity = Gravity.TOP or Gravity.LEFT
        params.x = point.x - m.display.left
        params.y = point.y - m.display.top
        update(root, params)
    }

    private fun onSizeChanged(w: Int, h: Int) {
        if (dragging || anim?.isActive == true) return
        root.post { if (!dragging && anim?.isActive != true) placeResting(w, h) }
    }

    private fun onDisplayChanged() {
        if (dragging) return
        anim?.cancel()
        val (w, h) = currentSize()
        placeResting(w, h)
        styleRoot?.let { layoutStyle(); update(it, styleParams) }
    }

    // ---- drag, snap, close ----

    private fun dragStart() {
        dragging = true
        collapseJob?.cancel()
        closeStyle()
        ui.dragging = true
        dragOrigin = position
        placeAbsolute(position)
        showCloseTarget()
    }

    private fun drag(dx: Float, dy: Float) {
        val m = metrics()
        val (w, h) = currentSize()
        var p = FloatGeometry.clampDrag(FloatPoint(dragOrigin.x + dx.roundToInt(), dragOrigin.y + dy.roundToInt()), w, h, m.display)
        val (tx, ty) = closeTargetCenter(m)
        val hot = FloatGeometry.overTarget(p.x + w / 2f, p.y + h / 2f, tx, ty, px(CLOSE_RADIUS_DP).toFloat())
        if (hot != ui.hot) {
            ui.hot = hot
            if (hot) root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        // Magnet: the widget sits in the target while it would close.
        if (hot) p = FloatPoint((tx - w / 2f).roundToInt(), (ty - h / 2f).roundToInt())
        placeAbsolute(p)
    }

    private fun dragEnd(vx: Float, vy: Float) {
        dragging = false
        ui.dragging = false
        hideCloseTarget()
        if (ui.hot) {
            ui.hot = false
            ui.closing = true
            root.performHapticFeedback(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS,
            )
            scope.launch {
                delay(CLOSE_ANIMATION_MS)
                onCloseRequested()
            }
            return
        }
        snapFrom(vx, vy)
    }

    /** Springs from the current position to the nearest side edge, then rests and persists. */
    private fun snapFrom(vx: Float, vy: Float) {
        val m = metrics()
        val (w, h) = currentSize()
        val target = FloatGeometry.snap(position, w, h, vx, vy, m.usable, margin, px(FLING_DP_PER_S).toFloat())
        val start = position
        anim?.cancel()
        anim = scope.launch(AndroidUiDispatcher.Main) {
            val a = Animatable(Offset(start.x.toFloat(), start.y.toFloat()), Offset.VectorConverter)
            val cap = px(MAX_SNAP_VELOCITY_DP).toFloat()
            a.animateTo(
                Offset(target.x.toFloat(), target.y.toFloat()),
                spring(dampingRatio = SNAP_DAMPING, stiffness = SNAP_STIFFNESS),
                initialVelocity = Offset(vx.coerceIn(-cap, cap), vy.coerceIn(-cap, cap)),
            ) { placeAbsolute(FloatPoint(value.x.roundToInt(), value.y.roundToInt())) }
            fractions = FloatGeometry.fractions(target, w, h, m.usable, margin)
            session.updateApp { it.copy(floatX = fractions.x, floatY = fractions.y) }
            placeResting(w, h)
            root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    private fun closeTargetCenter(m: Metrics): Pair<Float, Float> =
        m.usable.centerX.toFloat() to (m.usable.bottom - px(CLOSE_TARGET_BOTTOM_DP)).toFloat()

    private fun showCloseTarget() {
        removeCloseJob?.cancel()
        val view = closeRoot ?: FloatTouchLayout(context).also { layout ->
            layout.setViewTreeLifecycleOwner(service)
            layout.setViewTreeSavedStateRegistryOwner(service)
            layout.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            layout.addView(
                ComposeView(context).apply {
                    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                    setContent { FloatCloseOverlay(ui) }
                },
            )
            closeRoot = layout
        }
        val m = metrics()
        val size = px(FLOAT_CLOSE_WINDOW_DP.toFloat())
        val (cx, cy) = closeTargetCenter(m)
        closeParams.gravity = Gravity.TOP or Gravity.LEFT
        closeParams.width = size
        closeParams.height = size
        closeParams.x = (cx - size / 2f).roundToInt() - m.display.left
        closeParams.y = (cy - size / 2f).roundToInt() - m.display.top
        if (!view.isAttachedToWindow && view.parent == null) {
            try {
                wm.addView(view, closeParams)
            } catch (_: RuntimeException) {
                return
            }
        } else {
            update(view, closeParams)
        }
        ui.closeTargetVisible = true
    }

    private fun hideCloseTarget() {
        ui.closeTargetVisible = false
        removeCloseJob?.cancel()
        removeCloseJob = scope.launch {
            delay(CLOSE_TARGET_FADE_MS)
            removeCloseTarget()
        }
    }

    private fun removeCloseTarget() {
        // A see-through window still blocks touches to the app below on Android 12+, so it goes away.
        closeRoot?.let(::remove)
    }

    // ---- card ----

    private fun expand() {
        if (ui.mode == FloatMode.Card || dragging) return
        closeStyle()
        ui.mode = FloatMode.Card
        root.gestures = false
        scheduleCollapse()
    }

    private fun collapse() {
        collapseJob?.cancel()
        if (ui.mode == FloatMode.Widget) return
        ui.mode = FloatMode.Widget
        root.gestures = true
    }

    private fun scheduleCollapse() {
        collapseJob?.cancel()
        collapseJob = scope.launch {
            delay(CARD_TIMEOUT_MS)
            collapse()
        }
    }

    // ---- style panel ----

    private fun openStyle() {
        collapse()
        if (styleRoot != null) return
        val layout = FloatTouchLayout(context)
        layout.setViewTreeLifecycleOwner(service)
        layout.setViewTreeSavedStateRegistryOwner(service)
        layout.listener = object : FloatTouchLayout.Listener {
            override fun onOutside() {
                styleClosedAtMs = SystemClock.uptimeMillis()
                closeStyle()
            }
        }
        layout.addView(
            ComposeView(context).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent {
                    val app by session.app.collectAsStateWithLifecycle()
                    SpeedTheme(trueBlack = true) {
                        FloatStylePanel(
                            settings = app,
                            onShape = { shape -> setStyle { it.copy(floatShape = shape) } },
                            onSize = { size -> setStyle { it.copy(floatSize = size) } },
                            onOpacity = { value -> session.updateApp { it.copy(floatOpacity = FloatStyle.opacity(value)) } },
                            onDone = ::closeStyle,
                        )
                    }
                }
            },
        )
        layoutStyle()
        styleParams.title = context.getString(R.string.float_style_title)
        try {
            wm.addView(layout, styleParams)
            styleRoot = layout
        } catch (_: RuntimeException) {
            // Permission gone; the host notices and closes Float.
        }
    }

    private fun setStyle(transform: (AppSettings) -> AppSettings) {
        session.updateApp(transform)
        root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun layoutStyle() {
        val m = metrics()
        styleParams.gravity = Gravity.BOTTOM or Gravity.LEFT
        val width = minOf(m.usable.width - 2 * px(8f), px(STYLE_MAX_WIDTH_DP))
        styleParams.width = width
        styleParams.height = WindowManager.LayoutParams.WRAP_CONTENT
        styleParams.x = m.usable.left - m.display.left + (m.usable.width - width) / 2
        styleParams.y = m.display.bottom - m.usable.bottom + px(8f)
    }

    private fun closeStyle() {
        val view = styleRoot ?: return
        styleRoot = null
        remove(view)
    }

    private fun overlayParams(touchable: Boolean) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
            if (touchable) WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        windowAnimations = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
            fitInsetsSides = 0
        }
    }

    companion object {
        /** Gap between the window and the usable area's edge (plus the 8 dp shadow room inside). */
        private const val EDGE_MARGIN_DP = 2f
        private const val CLOSE_RADIUS_DP = 64f
        private const val CLOSE_TARGET_BOTTOM_DP = 88f
        private const val FLING_DP_PER_S = 900f
        private const val MAX_SNAP_VELOCITY_DP = 4000f
        private const val SNAP_DAMPING = 0.72f
        private const val SNAP_STIFFNESS = 420f
        private const val CARD_TIMEOUT_MS = 6_000L
        private const val CLOSE_ANIMATION_MS = 180L
        private const val CLOSE_TARGET_FADE_MS = 260L
        private const val TAP_AFTER_STYLE_MS = 400L
        private const val STYLE_MAX_WIDTH_DP = 380f
        private const val RELAYOUT_SETTLE_MS = 300L

        /**
         * A context for overlay windows on the default display: a window context on Android 11+
         * (correct metrics and configuration after rotation), themed like the app.
         */
        private fun overlayContext(service: TripService): Context {
            val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                service.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            } else {
                null
            }
            val base = if (display != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                service.createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            } else {
                service
            }
            return ContextThemeWrapper(base, R.style.Theme_Speedometer)
        }
    }
}
