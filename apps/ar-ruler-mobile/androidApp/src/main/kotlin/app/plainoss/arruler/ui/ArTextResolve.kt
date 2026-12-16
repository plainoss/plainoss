package app.plainoss.arruler.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.plainoss.arruler.R
import app.plainoss.arruler.core.ArText
import app.plainoss.arruler.core.DistanceUnit
import app.plainoss.arruler.core.MeasurementMode

@Composable
fun ArText.resolve(): String =
    when (this) {
        ArText.ArStatusStarting -> stringResource(R.string.ar_status_starting)
        ArText.ArStatusUpdating -> stringResource(R.string.ar_status_updating)
        ArText.ArStatusPermissionNeeded -> stringResource(R.string.ar_status_permission_needed)
        ArText.ArStatusCheckingSupport -> stringResource(R.string.ar_status_checking_support)
        ArText.ArStatusInstallServices -> stringResource(R.string.ar_status_install_services)
        ArText.ArStatusFindSurface -> stringResource(R.string.ar_status_find_surface)
        ArText.ArStatusAnchorLost -> stringResource(R.string.ar_status_anchor_lost)
        ArText.ArStatusAimTextured -> stringResource(R.string.ar_status_aim_textured)
        is ArText.ArStatusPointSelected -> stringResource(R.string.ar_status_point_selected, pointNumber.toString())
        ArText.ArStatusSurfaceFound -> stringResource(R.string.ar_status_surface_found)

        ArText.ArErrorUnsupported -> stringResource(R.string.ar_error_unsupported)
        ArText.ArErrorUnsupportedArkit -> stringResource(R.string.ar_error_start_failed)
        ArText.ArErrorCheckFailed -> stringResource(R.string.ar_error_check_failed)
        ArText.ArErrorInstallDeclined -> stringResource(R.string.ar_error_install_declined)
        ArText.ArErrorInstallUpdate -> stringResource(R.string.ar_error_install_update)
        ArText.ArErrorAppTooOld -> stringResource(R.string.ar_error_app_too_old)
        ArText.ArErrorCameraUnavailable -> stringResource(R.string.ar_error_camera_unavailable)
        ArText.ArErrorCameraDisabled -> stringResource(R.string.ar_error_camera_disabled)
        ArText.ArErrorStartFailed -> stringResource(R.string.ar_error_start_failed)
        ArText.ArErrorDisplayFailed -> stringResource(R.string.ar_error_display_failed)
        ArText.ArErrorTrackingUnrecoverable -> stringResource(R.string.ar_error_tracking_unrecoverable)
        ArText.ArErrorTrackingInterrupted -> stringResource(R.string.ar_error_tracking_interrupted)

        ArText.ArPlaceWaitTracking -> stringResource(R.string.ar_place_wait_tracking)
        ArText.ArPlaceNoSurface -> stringResource(R.string.ar_place_no_surface)
        ArText.ArPlaceSurfaceLost -> stringResource(R.string.ar_place_surface_lost)
        ArText.ArPlaceLimitReached -> stringResource(R.string.ar_place_limit_reached)
        ArText.ArPlaceSurfaceChanged -> stringResource(R.string.ar_place_surface_changed)
        is ArText.ArPlaceMaxPoints -> stringResource(R.string.ar_place_max_points, maxPoints.toString())

        ArText.ArTrackingLight -> stringResource(R.string.ar_tracking_light)
        ArText.ArTrackingMotion -> stringResource(R.string.ar_tracking_motion)
        ArText.ArTrackingFeatures -> stringResource(R.string.ar_tracking_features)
        ArText.ArTrackingCameraBusy -> stringResource(R.string.ar_tracking_camera_busy)
        ArText.ArTrackingBadState -> stringResource(R.string.ar_tracking_bad_state)

        ArText.MeasureNoticePausedReady -> stringResource(R.string.measure_notice_paused_ready)
        ArText.MeasureNoticePausedAim -> stringResource(R.string.measure_notice_paused_aim)
        ArText.MeasureNoticeOutsideView -> stringResource(R.string.measure_notice_outside_view)
        ArText.MeasureNoticeBehindControls -> stringResource(R.string.measure_notice_behind_controls)
        ArText.MeasureNoticeOverlap -> stringResource(R.string.measure_notice_overlap)
        ArText.MeasureNoticeEdgeOn -> stringResource(R.string.measure_notice_edge_on)

        is ArText.MeasureGuideMovePoint -> stringResource(R.string.measure_guide_move_point, pointNumber.toString())
        ArText.MeasureGuideAreaClosed -> stringResource(R.string.measure_guide_area_closed)
        ArText.MeasureHintCloseArea -> stringResource(R.string.measure_hint_close_area)
        ArText.MeasureGuideFindSurface -> stringResource(R.string.measure_guide_find_surface)
        ArText.MeasureGuideDistancesDone -> stringResource(R.string.measure_guide_distances_done)
        is ArText.MeasureGuideDistanceEnd -> stringResource(R.string.measure_guide_distance_end, distanceNumber.toString())
        ArText.MeasureGuideReady -> stringResource(R.string.measure_guide_ready)
        ArText.MeasureGuideStart -> stringResource(R.string.measure_guide_start)
        ArText.MeasureGuideAngleVertex -> stringResource(R.string.measure_guide_angle_vertex)
        ArText.MeasureGuideAngleArm -> stringResource(R.string.measure_guide_angle_arm)
        ArText.MeasureGuideAreaCorner -> stringResource(R.string.measure_guide_area_corner)
        ArText.MeasureGuideNext -> stringResource(R.string.measure_guide_next)

        ArText.HistoryChooseLimitFirst -> stringResource(R.string.history_choose_limit_first)
        ArText.HistoryUpdateFailed -> stringResource(R.string.history_update_failed)
        ArText.MeasureSaveFailed -> stringResource(R.string.measure_save_failed)
        is ArText.MeasureSaved -> stringResource(R.string.measure_saved, formatted)
        ArText.ShareCopied -> stringResource(R.string.share_copied)
        ArText.ShareClipLabel -> stringResource(R.string.share_clip_label)
        ArText.MeasureDefaultName -> stringResource(R.string.measure_default_name)
        ArText.DevPracticeName -> stringResource(R.string.dev_practice_name)
    }

fun Context.resolveArText(text: ArText): String =
    when (text) {
        ArText.ArStatusStarting -> getString(R.string.ar_status_starting)
        ArText.ArStatusUpdating -> getString(R.string.ar_status_updating)
        ArText.ArStatusPermissionNeeded -> getString(R.string.ar_status_permission_needed)
        ArText.ArStatusCheckingSupport -> getString(R.string.ar_status_checking_support)
        ArText.ArStatusInstallServices -> getString(R.string.ar_status_install_services)
        ArText.ArStatusFindSurface -> getString(R.string.ar_status_find_surface)
        ArText.ArStatusAnchorLost -> getString(R.string.ar_status_anchor_lost)
        ArText.ArStatusAimTextured -> getString(R.string.ar_status_aim_textured)
        is ArText.ArStatusPointSelected -> getString(R.string.ar_status_point_selected, text.pointNumber.toString())
        ArText.ArStatusSurfaceFound -> getString(R.string.ar_status_surface_found)

        ArText.ArErrorUnsupported -> getString(R.string.ar_error_unsupported)
        ArText.ArErrorUnsupportedArkit -> getString(R.string.ar_error_start_failed)
        ArText.ArErrorCheckFailed -> getString(R.string.ar_error_check_failed)
        ArText.ArErrorInstallDeclined -> getString(R.string.ar_error_install_declined)
        ArText.ArErrorInstallUpdate -> getString(R.string.ar_error_install_update)
        ArText.ArErrorAppTooOld -> getString(R.string.ar_error_app_too_old)
        ArText.ArErrorCameraUnavailable -> getString(R.string.ar_error_camera_unavailable)
        ArText.ArErrorCameraDisabled -> getString(R.string.ar_error_camera_disabled)
        ArText.ArErrorStartFailed -> getString(R.string.ar_error_start_failed)
        ArText.ArErrorDisplayFailed -> getString(R.string.ar_error_display_failed)
        ArText.ArErrorTrackingUnrecoverable -> getString(R.string.ar_error_tracking_unrecoverable)
        ArText.ArErrorTrackingInterrupted -> getString(R.string.ar_error_tracking_interrupted)

        ArText.ArPlaceWaitTracking -> getString(R.string.ar_place_wait_tracking)
        ArText.ArPlaceNoSurface -> getString(R.string.ar_place_no_surface)
        ArText.ArPlaceSurfaceLost -> getString(R.string.ar_place_surface_lost)
        ArText.ArPlaceLimitReached -> getString(R.string.ar_place_limit_reached)
        ArText.ArPlaceSurfaceChanged -> getString(R.string.ar_place_surface_changed)
        is ArText.ArPlaceMaxPoints -> getString(R.string.ar_place_max_points, text.maxPoints.toString())

        ArText.ArTrackingLight -> getString(R.string.ar_tracking_light)
        ArText.ArTrackingMotion -> getString(R.string.ar_tracking_motion)
        ArText.ArTrackingFeatures -> getString(R.string.ar_tracking_features)
        ArText.ArTrackingCameraBusy -> getString(R.string.ar_tracking_camera_busy)
        ArText.ArTrackingBadState -> getString(R.string.ar_tracking_bad_state)

        ArText.MeasureNoticePausedReady -> getString(R.string.measure_notice_paused_ready)
        ArText.MeasureNoticePausedAim -> getString(R.string.measure_notice_paused_aim)
        ArText.MeasureNoticeOutsideView -> getString(R.string.measure_notice_outside_view)
        ArText.MeasureNoticeBehindControls -> getString(R.string.measure_notice_behind_controls)
        ArText.MeasureNoticeOverlap -> getString(R.string.measure_notice_overlap)
        ArText.MeasureNoticeEdgeOn -> getString(R.string.measure_notice_edge_on)

        is ArText.MeasureGuideMovePoint -> getString(R.string.measure_guide_move_point, text.pointNumber.toString())
        ArText.MeasureGuideAreaClosed -> getString(R.string.measure_guide_area_closed)
        ArText.MeasureHintCloseArea -> getString(R.string.measure_hint_close_area)
        ArText.MeasureGuideFindSurface -> getString(R.string.measure_guide_find_surface)
        ArText.MeasureGuideDistancesDone -> getString(R.string.measure_guide_distances_done)
        is ArText.MeasureGuideDistanceEnd -> getString(R.string.measure_guide_distance_end, text.distanceNumber.toString())
        ArText.MeasureGuideReady -> getString(R.string.measure_guide_ready)
        ArText.MeasureGuideStart -> getString(R.string.measure_guide_start)
        ArText.MeasureGuideAngleVertex -> getString(R.string.measure_guide_angle_vertex)
        ArText.MeasureGuideAngleArm -> getString(R.string.measure_guide_angle_arm)
        ArText.MeasureGuideAreaCorner -> getString(R.string.measure_guide_area_corner)
        ArText.MeasureGuideNext -> getString(R.string.measure_guide_next)

        ArText.HistoryChooseLimitFirst -> getString(R.string.history_choose_limit_first)
        ArText.HistoryUpdateFailed -> getString(R.string.history_update_failed)
        ArText.MeasureSaveFailed -> getString(R.string.measure_save_failed)
        is ArText.MeasureSaved -> getString(R.string.measure_saved, text.formatted)
        ArText.ShareCopied -> getString(R.string.share_copied)
        ArText.ShareClipLabel -> getString(R.string.share_clip_label)
        ArText.MeasureDefaultName -> getString(R.string.measure_default_name)
        ArText.DevPracticeName -> getString(R.string.dev_practice_name)
    }

internal val DistanceUnit.nameRes: Int
    @StringRes
    get() =
        when (this) {
            DistanceUnit.METERS -> R.string.unit_meters
            DistanceUnit.CENTIMETERS -> R.string.unit_centimeters
            DistanceUnit.MILLIMETERS -> R.string.unit_millimeters
            DistanceUnit.INCHES -> R.string.unit_inches
            DistanceUnit.FEET -> R.string.unit_feet
            DistanceUnit.YARDS -> R.string.unit_yards
        }

val MeasurementMode.labelRes: Int
    @StringRes
    get() =
        when (this) {
            MeasurementMode.DISTANCE -> R.string.mode_distance
            MeasurementMode.PATH -> R.string.mode_path
            MeasurementMode.AREA -> R.string.mode_area
            MeasurementMode.ANGLE -> R.string.mode_angle
        }
