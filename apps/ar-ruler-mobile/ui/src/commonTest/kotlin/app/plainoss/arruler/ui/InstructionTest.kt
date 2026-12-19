package app.plainoss.arruler.ui

import app.plainoss.arruler.UiText
import app.plainoss.arruler.ar.ArFrame
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.MeasurementSnapshot
import app.plainoss.arruler.core.Point3D
import app.plainoss.arruler.resources.*
import kotlin.test.Test
import kotlin.test.assertEquals

class InstructionTest {
    private val tracking = ArFrame(tracking = true, target = Point3D.ZERO)
    private val a = Point3D.ZERO
    private val b = Point3D(1.0, 0.0, 0.0)
    private val c = Point3D(1.0, 0.0, 1.0)

    @Test
    fun trackingProblemsComeFirst() {
        val lost = ArFrame(tracking = false, status = UiText(Res.string.ar_tracking_motion))
        assertEquals(UiText(Res.string.ar_tracking_motion), instruction(MeasurementSnapshot(), lost))
        val anchorLost = tracking.copy(anchorsTracking = false, status = UiText(Res.string.ar_status_anchor_lost))
        assertEquals(UiText(Res.string.ar_status_anchor_lost), instruction(MeasurementSnapshot(), anchorLost))
    }

    @Test
    fun movingAPointNamesItFromOne() {
        assertEquals(
            UiText(Res.string.measure_guide_move_point, listOf("2")),
            instruction(MeasurementSnapshot(points = listOf(a, b)), tracking.copy(selectedPointIndex = 1)),
        )
    }

    @Test
    fun distancesAskForEachEndpointInTurn() {
        assertEquals(UiText(Res.string.measure_guide_start), instruction(MeasurementSnapshot(), tracking))
        assertEquals(
            UiText(Res.string.measure_guide_distance_end, listOf("1")),
            instruction(MeasurementSnapshot(points = listOf(a)), tracking),
        )
        assertEquals(
            UiText(Res.string.measure_guide_distances_done),
            instruction(MeasurementSnapshot(points = listOf(a, b)), tracking),
        )
        assertEquals(
            UiText(Res.string.measure_guide_distance_end, listOf("2")),
            instruction(MeasurementSnapshot(points = listOf(a, b, c)), tracking),
        )
    }

    @Test
    fun withoutASurfaceTheUserIsAskedToFindOne() {
        assertEquals(
            UiText(Res.string.measure_guide_find_surface),
            instruction(MeasurementSnapshot(points = listOf(a)), tracking.copy(target = null)),
        )
    }

    @Test
    fun areasAskForCornersThenClosing() {
        val area = MeasurementSnapshot(MeasurementMode.AREA, listOf(a, b))
        assertEquals(UiText(Res.string.measure_guide_area_corner), instruction(area, tracking))
        val closable = MeasurementSnapshot(MeasurementMode.AREA, listOf(a, b, c))
        assertEquals(UiText(Res.string.measure_hint_close_area), instruction(closable, tracking))
        assertEquals(UiText(Res.string.measure_guide_area_closed), instruction(closable.closeArea(), tracking))
    }

    @Test
    fun anglesAskForTheVertexThenTheSecondArm() {
        assertEquals(
            UiText(Res.string.measure_guide_angle_vertex),
            instruction(MeasurementSnapshot(MeasurementMode.ANGLE, listOf(a)), tracking),
        )
        assertEquals(
            UiText(Res.string.measure_guide_angle_arm),
            instruction(MeasurementSnapshot(MeasurementMode.ANGLE, listOf(a, b)), tracking),
        )
    }
}
