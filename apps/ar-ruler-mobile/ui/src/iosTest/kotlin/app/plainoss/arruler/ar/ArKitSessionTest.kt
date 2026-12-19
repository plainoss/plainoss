@file:OptIn(kotlinx.cinterop.BetaInteropApi::class)

package app.plainoss.arruler.ar

import app.plainoss.arruler.UiText
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.platform.ArCapture
import app.plainoss.arruler.resources.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.UIKit.UIView

/** An ARKit stand-in: every raycast hits the floor at the next queued point. */
private class FakeBridge(override val isSupported: Boolean = true) : ArKitBridge {
    val anchors = linkedMapOf<String, ArKitPoint>()
    var hits = ArrayDeque<ArKitPoint>()
    var center: ArKitPoint? = ArKitPoint(0.0, 0.0, -1.0)
    var runs = 0
    var resets = 0
    var paused = 0
    private var nextId = 0

    override fun cameraView() = UIView()
    override fun run(listener: ArKitListener, reset: Boolean) {
        runs++
        if (reset) { resets++; anchors.clear() }
    }
    override fun pause() { paused++ }
    override fun raycast(x: Float, y: Float): ArKitPoint? =
        if (x == WIDTH / 2f && y == HEIGHT / 2f) center else hits.removeFirstOrNull()
    override fun addAnchor(point: ArKitPoint): String = "a${nextId++}".also { anchors[it] = point }
    override fun removeAnchor(id: String) { anchors.remove(id) }
    override fun snapshot(): NSData? = NSString.create(string = "jpeg").dataUsingEncoding(NSUTF8StringEncoding)

    fun frame(tracking: ArKitTracking = ArKitTracking.NORMAL) =
        ArKitFrame(tracking, IDENTITY, WIDTH, HEIGHT, LinkedHashMap(anchors))

    companion object {
        const val WIDTH = 1000
        const val HEIGHT = 2000
        val IDENTITY = List(16) { if (it % 5 == 0) 1f else 0f }
    }
}

class ArKitSessionTest {
    private val bridge = FakeBridge()
    private val session = ArKitSession(bridge)
    private var frame = ArFrame()
    private val errors = mutableListOf<UiText>()

    init {
        session.onFrame = { frame = it }
        session.onError = { errors += it }
    }

    private fun place(x: Double, z: Double) {
        bridge.hits.addLast(ArKitPoint(x, 0.0, z))
        session.requestAddPoint(10f, 10f)
    }

    private fun running(): ArKitSession {
        session.resume()
        session.onFrame(bridge.frame())
        return session
    }

    @Test
    fun unsupportedDevicesReportAnError() {
        val unsupported = ArKitSession(FakeBridge(isSupported = false))
        val reported = mutableListOf<UiText>()
        unsupported.onError = { reported += it }
        unsupported.resume()
        assertEquals(listOf(UiText(Res.string.ar_error_unsupported_arkit)), reported)
    }

    @Test
    fun framesReportTrackingTargetAndProjection() {
        running()
        assertTrue(frame.tracking)
        assertEquals(UiText(Res.string.ar_status_surface_found), frame.status)
        assertNotNull(frame.target)
        assertEquals(MeasurementMode.DISTANCE, frame.mode)
        session.onFrame(bridge.frame(ArKitTracking.EXCESSIVE_MOTION))
        // Throttled: the next frame within 50 ms is skipped, so force one through a command.
        session.requestCancelSelection()
        assertFalse(frame.tracking)
        assertEquals(UiText(Res.string.ar_tracking_motion), frame.status)
    }

    @Test
    fun placesMovesAndUndoesPoints() {
        running()
        place(0.0, 0.0)
        place(1.0, 0.0)
        assertEquals(2, frame.points.size)
        assertEquals(1.0, frame.points[1].x)
        // A third point starts a new distance pair, keeping both.
        place(2.0, 0.0)
        assertEquals(3, frame.points.size)
        session.requestSelectPoint(0)
        assertEquals(0, frame.selectedPointIndex)
        place(0.5, 0.0)
        assertNull(frame.selectedPointIndex)
        assertEquals(0.5, frame.points[0].x)
        assertEquals(3, bridge.anchors.size)
        session.undo()
        assertEquals(2, frame.points.size)
        session.clear()
        assertTrue(frame.points.isEmpty())
        assertTrue(bridge.anchors.isEmpty())
    }

    @Test
    fun areasCloseAndReopen() {
        running()
        session.mode = MeasurementMode.AREA
        place(0.0, 0.0)
        place(1.0, 0.0)
        session.closeArea()
        assertFalse(frame.areaClosed)
        place(1.0, 1.0)
        session.closeArea()
        assertTrue(frame.areaClosed)
        session.undo()
        assertFalse(frame.areaClosed)
        assertEquals(3, frame.points.size)
        session.closeArea()
        // Adding after closing starts a new area.
        place(5.0, 5.0)
        assertEquals(1, frame.points.size)
        assertFalse(frame.areaClosed)
    }

    @Test
    fun placingWithoutTrackingOrSurfaceExplainsWhy() {
        running()
        session.requestAddPoint(10f, 10f)
        assertTrue(frame.points.isEmpty())
        assertEquals(UiText(Res.string.ar_place_no_surface), frame.status)
        session.onFrame(bridge.frame(ArKitTracking.INSUFFICIENT_FEATURES))
        place(0.0, 0.0)
        assertTrue(frame.points.isEmpty())
    }

    @Test
    fun lostAnchorsBlockPlacementAndSaving() {
        running()
        place(0.0, 0.0)
        session.onFrame(bridge.frame())
        // ARKit stops listing the anchor.
        bridge.anchors.clear()
        session.onFrame(bridge.frame())
        place(1.0, 0.0)
        assertEquals(1, frame.points.size)
        assertFalse(frame.anchorsTracking)
        var result: Result<ArCapture>? = null
        session.requestCapture { result = it }
        session.requestCancelSelection()
        assertTrue(result!!.isFailure)
    }

    @Test
    fun capturesTheNextFrame() {
        running()
        place(0.0, 0.0)
        place(1.0, 0.0)
        var result: Result<ArCapture>? = null
        session.requestCapture { result = it }
        assertNull(result)
        session.requestCancelSelection()
        val capture = result!!.getOrThrow()
        assertEquals(2, capture.frame.points.size)
        var cancelled: Result<ArCapture>? = null
        session.requestCapture { cancelled = it }
        session.pause()
        assertTrue(cancelled!!.isFailure)
        assertEquals(1, bridge.paused)
    }

    @Test
    fun aFailedSessionResetsOnRetry() {
        running()
        place(0.0, 0.0)
        session.onSessionFailed(ArKitFailure.CAMERA_UNAVAILABLE)
        assertEquals(listOf(UiText(Res.string.ar_error_camera_unavailable)), errors)
        session.resume()
        assertEquals(1, bridge.resets)
        session.onFrame(bridge.frame())
        assertTrue(frame.points.isEmpty())
    }
}
