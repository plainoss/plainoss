package app.plainoss.arruler.core

import app.plainoss.arruler.ar.ArFrame

/** The guidance line for the AR camera: tracking problems first, then the next step for [snapshot]. */
fun instruction(snapshot: MeasurementSnapshot, frame: ArFrame): ArText =
    when {
        !frame.tracking || !frame.anchorsTracking -> frame.status
        frame.selectedPointIndex != null -> ArText.MeasureGuideMovePoint(frame.selectedPointIndex + 1)
        snapshot.mode == MeasurementMode.AREA && snapshot.areaClosed -> ArText.MeasureGuideAreaClosed
        snapshot.canCloseArea -> ArText.MeasureHintCloseArea
        frame.target == null -> ArText.MeasureGuideFindSurface
        snapshot.mode == MeasurementMode.DISTANCE && snapshot.isComplete -> ArText.MeasureGuideDistancesDone
        snapshot.mode == MeasurementMode.DISTANCE && snapshot.points.size % 2 == 1 ->
            ArText.MeasureGuideDistanceEnd(snapshot.points.size / 2 + 1)
        snapshot.isComplete -> ArText.MeasureGuideReady
        snapshot.points.isEmpty() -> ArText.MeasureGuideStart
        snapshot.mode == MeasurementMode.ANGLE && snapshot.points.size == 1 -> ArText.MeasureGuideAngleVertex
        snapshot.mode == MeasurementMode.ANGLE -> ArText.MeasureGuideAngleArm
        snapshot.mode == MeasurementMode.AREA -> ArText.MeasureGuideAreaCorner
        else -> ArText.MeasureGuideNext
    }

/**
 * Derived warning/notice priority chain for the active measurement:
 * paused tracking -> outside camera view -> behind HUD controls -> overlapping/edge-on line.
 */
fun measurementNotice(
    practice: Boolean,
    snapshot: MeasurementSnapshot,
    canMeasure: Boolean,
    overlayProjection: MeasurementProjection,
    cameraProjection: MeasurementProjection,
    previewValue: Double,
): ArText? =
    when {
        practice || snapshot.points.isEmpty() -> null
        !canMeasure ->
            if (snapshot.isReady) ArText.MeasureNoticePausedReady
            else ArText.MeasureNoticePausedAim
        overlayProjection.isOutsideView -> ArText.MeasureNoticeOutsideView
        cameraProjection.isOutsideView -> ArText.MeasureNoticeBehindControls
        overlayProjection.isEdgeOn ->
            if (previewValue == 0.0) ArText.MeasureNoticeOverlap
            else ArText.MeasureNoticeEdgeOn
        else -> null
    }
