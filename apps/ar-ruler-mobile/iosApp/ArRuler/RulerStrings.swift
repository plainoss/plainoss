import ArRulerShared
import Foundation

enum RulerStrings {
    static func localized(_ key: String.LocalizationValue) -> String {
        String(localized: key, bundle: .main)
    }

    static func formatted(_ key: String, _ args: CVarArg...) -> String {
        let format = NSLocalizedString(key, bundle: .main, comment: "")
        return String(format: format, locale: Locale.current, arguments: args)
    }

    static func plural(_ key: String, count: Int, _ extraArgs: CVarArg...) -> String {
        let format = NSLocalizedString(key, bundle: .main, comment: "")
        if extraArgs.isEmpty {
            return String.localizedStringWithFormat(format, Int64(count))
        }
        return withVaList([Int64(count)] + extraArgs) { ptr in
            NSString(format: format, locale: Locale.current, arguments: ptr) as String
        }
    }

    static func pluralStringArg(_ key: String, count: Int) -> String {
        let format = NSLocalizedString(key, bundle: .main, comment: "")
        return String.localizedStringWithFormat(format, "\(count)" as NSString, Int64(count))
    }

    static func historyRecordSummary(mode: MeasurementMode, pointCount: Int) -> String {
        let format = NSLocalizedString("history_record_summary", bundle: .main, comment: "")
        return String.localizedStringWithFormat(
            format,
            modeLabel(mode) as NSString,
            "\(pointCount)" as NSString,
            Int64(pointCount)
        )
    }

    static func modeLabel(_ mode: MeasurementMode) -> String {
        switch mode {
        case .distance: return localized("mode_distance")
        case .path: return localized("mode_path")
        case .area: return localized("mode_area")
        case .angle: return localized("mode_angle")
        }
    }

    static func unitName(_ unit: DistanceUnit) -> String {
        switch unit {
        case .meters: return localized("unit_meters")
        case .centimeters: return localized("unit_centimeters")
        case .millimeters: return localized("unit_millimeters")
        case .inches: return localized("unit_inches")
        case .feet: return localized("unit_feet")
        case .yards: return localized("unit_yards")
        }
    }

    static func angleUnitName(_ unit: AngleUnit) -> String {
        switch unit {
        case .degrees: return localized("unit_degrees")
        case .radians: return localized("unit_radians")
        }
    }

    static func resolve(_ text: ArText) -> String {
        switch onEnum(of: text) {
        case .arStatusStarting: return localized("ar_status_starting")
        case .arStatusUpdating: return localized("ar_status_updating")
        case .arStatusPermissionNeeded: return localized("ar_status_permission_needed")
        case .arStatusCheckingSupport: return localized("ar_status_find_surface")
        case .arStatusInstallServices: return localized("ar_status_find_surface")
        case .arStatusFindSurface: return localized("ar_status_find_surface")
        case .arStatusAnchorLost: return localized("ar_status_anchor_lost")
        case .arStatusAimTextured: return localized("ar_status_aim_textured")
        case .arStatusPointSelected(let v): return formatted("ar_status_point_selected", "\(v.pointNumber)")
        case .arStatusSurfaceFound: return localized("ar_status_surface_found")

        case .arErrorUnsupported: return localized("ar_error_unsupported_arkit")
        case .arErrorUnsupportedArkit: return localized("ar_error_unsupported_arkit")
        case .arErrorCheckFailed: return localized("ar_error_start_failed")
        case .arErrorInstallDeclined: return localized("ar_error_start_failed")
        case .arErrorInstallUpdate: return localized("ar_error_start_failed")
        case .arErrorAppTooOld: return localized("ar_error_start_failed")
        case .arErrorCameraUnavailable: return localized("ar_error_camera_unavailable")
        case .arErrorCameraDisabled: return localized("ar_error_camera_disabled")
        case .arErrorStartFailed: return localized("ar_error_start_failed")
        case .arErrorDisplayFailed: return localized("ar_error_start_failed")
        case .arErrorTrackingUnrecoverable: return localized("ar_error_start_failed")
        case .arErrorTrackingInterrupted: return localized("ar_error_start_failed")

        case .arPlaceWaitTracking: return localized("ar_place_wait_tracking")
        case .arPlaceNoSurface: return localized("ar_place_no_surface")
        case .arPlaceSurfaceLost: return localized("ar_place_surface_lost")
        case .arPlaceLimitReached: return localized("ar_place_max_points")
        case .arPlaceSurfaceChanged: return localized("ar_place_surface_lost")
        case .arPlaceMaxPoints(let v): return formatted("ar_place_max_points", "\(v.maxPoints)")

        case .arTrackingLight: return localized("ar_status_find_surface")
        case .arTrackingMotion: return localized("ar_tracking_motion")
        case .arTrackingFeatures: return localized("ar_tracking_features")
        case .arTrackingCameraBusy: return localized("ar_tracking_camera_busy")
        case .arTrackingBadState: return localized("ar_error_start_failed")

        case .measureNoticePausedReady: return localized("measure_notice_paused_ready")
        case .measureNoticePausedAim: return localized("measure_notice_paused_aim")
        case .measureNoticeOutsideView: return localized("measure_notice_outside_view")
        case .measureNoticeBehindControls: return localized("measure_notice_behind_controls")
        case .measureNoticeOverlap: return localized("measure_notice_overlap")
        case .measureNoticeEdgeOn: return localized("measure_notice_edge_on")

        case .measureGuideMovePoint(let v): return formatted("measure_guide_move_point", "\(v.pointNumber)")
        case .measureGuideAreaClosed: return localized("measure_guide_area_closed")
        case .measureHintCloseArea: return localized("measure_hint_close_area")
        case .measureGuideFindSurface: return localized("measure_guide_find_surface")
        case .measureGuideDistancesDone: return localized("measure_guide_distances_done")
        case .measureGuideDistanceEnd(let v): return formatted("measure_guide_distance_end", "\(v.distanceNumber)")
        case .measureGuideReady: return localized("measure_guide_ready")
        case .measureGuideStart: return localized("measure_guide_start")
        case .measureGuideAngleVertex: return localized("measure_guide_angle_vertex")
        case .measureGuideAngleArm: return localized("measure_guide_angle_arm")
        case .measureGuideAreaCorner: return localized("measure_guide_area_corner")
        case .measureGuideNext: return localized("measure_guide_next")

        case .historyChooseLimitFirst: return localized("history_choose_limit_first")
        case .historyUpdateFailed: return localized("history_update_failed")
        case .measureSaveFailed: return localized("measure_save_failed")
        case .measureSaved(let v): return formatted("measure_saved", v.formatted)
        case .shareCopied: return localized("share_copied")
        case .shareClipLabel: return localized("share_clip_label")
        case .measureDefaultName: return localized("measure_default_name")
        case .devPracticeName: return localized("measure_default_name")
        }
    }
}
