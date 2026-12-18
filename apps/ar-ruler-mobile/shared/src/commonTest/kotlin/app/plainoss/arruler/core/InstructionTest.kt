package app.plainoss.arruler.core

import app.plainoss.arruler.ar.ArFrame
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InstructionTest {
    private val tracking = ArFrame(tracking = true, target = Point3D.ZERO)
    private val a = Point3D.ZERO
    private val b = Point3D(1.0, 0.0, 0.0)
    private val c = Point3D(1.0, 0.0, 1.0)

    @Test
    fun trackingProblemsComeFirst() {
        val lost = ArFrame(tracking = false, status = ArText.ArTrackingMotion)
        assertEquals(ArText.ArTrackingMotion, instruction(MeasurementSnapshot(), lost))
        val anchorLost = tracking.copy(anchorsTracking = false, status = ArText.ArStatusAnchorLost)
        assertEquals(ArText.ArStatusAnchorLost, instruction(MeasurementSnapshot(), anchorLost))
    }

    @Test
    fun movingAPointNamesItFromOne() {
        assertEquals(
            ArText.MeasureGuideMovePoint(2),
            instruction(MeasurementSnapshot(points = listOf(a, b)), tracking.copy(selectedPointIndex = 1)),
        )
    }

    @Test
    fun distancesAskForEachEndpointInTurn() {
        assertEquals(ArText.MeasureGuideStart, instruction(MeasurementSnapshot(), tracking))
        assertEquals(
            ArText.MeasureGuideDistanceEnd(1),
            instruction(MeasurementSnapshot(points = listOf(a)), tracking),
        )
        assertEquals(
            ArText.MeasureGuideDistancesDone,
            instruction(MeasurementSnapshot(points = listOf(a, b)), tracking),
        )
        assertEquals(
            ArText.MeasureGuideDistanceEnd(2),
            instruction(MeasurementSnapshot(points = listOf(a, b, c)), tracking),
        )
    }

    @Test
    fun withoutASurfaceTheUserIsAskedToFindOne() {
        assertEquals(
            ArText.MeasureGuideFindSurface,
            instruction(MeasurementSnapshot(points = listOf(a)), tracking.copy(target = null)),
        )
    }

    @Test
    fun areasAskForCornersThenClosing() {
        val area = MeasurementSnapshot(MeasurementMode.AREA, listOf(a, b))
        assertEquals(ArText.MeasureGuideAreaCorner, instruction(area, tracking))
        val closable = MeasurementSnapshot(MeasurementMode.AREA, listOf(a, b, c))
        assertEquals(ArText.MeasureHintCloseArea, instruction(closable, tracking))
        assertEquals(ArText.MeasureGuideAreaClosed, instruction(closable.closeArea(), tracking))
    }

    @Test
    fun anglesAskForTheVertexThenTheSecondArm() {
        assertEquals(
            ArText.MeasureGuideAngleVertex,
            instruction(MeasurementSnapshot(MeasurementMode.ANGLE, listOf(a)), tracking),
        )
        assertEquals(
            ArText.MeasureGuideAngleArm,
            instruction(MeasurementSnapshot(MeasurementMode.ANGLE, listOf(a, b)), tracking),
        )
    }

    @Test
    fun measurementNoticePriorityChainOrdersWarningsCorrectly() {
        val onePoint = MeasurementSnapshot(MeasurementMode.DISTANCE, listOf(a))
        val twoPoints = MeasurementSnapshot(MeasurementMode.DISTANCE, listOf(a, b))
        val clearProj = MeasurementProjection(emptyList(), emptyList(), isOutsideView = false, isEdgeOn = false)
        val outsideProj = MeasurementProjection(emptyList(), emptyList(), isOutsideView = true, isEdgeOn = false)
        val edgeOnProj = MeasurementProjection(emptyList(), emptyList(), isOutsideView = false, isEdgeOn = true)

        assertNull(measurementNotice(true, twoPoints, false, outsideProj, outsideProj, 0.0))
        assertNull(measurementNotice(false, MeasurementSnapshot(), false, outsideProj, outsideProj, 0.0))

        assertEquals(
            ArText.MeasureNoticePausedReady,
            measurementNotice(false, twoPoints, false, outsideProj, outsideProj, 1.0),
        )
        assertEquals(
            ArText.MeasureNoticePausedAim,
            measurementNotice(false, onePoint, false, outsideProj, outsideProj, 1.0),
        )
        assertEquals(
            ArText.MeasureNoticeOutsideView,
            measurementNotice(false, twoPoints, true, outsideProj, clearProj, 1.0),
        )
        assertEquals(
            ArText.MeasureNoticeBehindControls,
            measurementNotice(false, twoPoints, true, clearProj, outsideProj, 1.0),
        )
        assertEquals(
            ArText.MeasureNoticeOverlap,
            measurementNotice(false, twoPoints, true, edgeOnProj, clearProj, 0.0),
        )
        assertEquals(
            ArText.MeasureNoticeEdgeOn,
            measurementNotice(false, twoPoints, true, edgeOnProj, clearProj, 0.5),
        )
        assertNull(measurementNotice(false, twoPoints, true, clearProj, clearProj, 1.0))
    }
}
