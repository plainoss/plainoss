package app.plainoss.arruler.core

/**
 * Platform-neutral semantic text keys and typed arguments returned by shared AR and state logic.
 * Resolved to localized strings by Jetpack Compose on Android and `Localizable.xcstrings` on iOS.
 */
sealed interface ArText {
    data object ArStatusStarting : ArText
    data object ArStatusUpdating : ArText
    data object ArStatusPermissionNeeded : ArText
    data object ArStatusCheckingSupport : ArText
    data object ArStatusInstallServices : ArText
    data object ArStatusFindSurface : ArText
    data object ArStatusAnchorLost : ArText
    data object ArStatusAimTextured : ArText
    data class ArStatusPointSelected(val pointNumber: Int) : ArText
    data object ArStatusSurfaceFound : ArText

    data object ArErrorUnsupported : ArText
    data object ArErrorUnsupportedArkit : ArText
    data object ArErrorCheckFailed : ArText
    data object ArErrorInstallDeclined : ArText
    data object ArErrorInstallUpdate : ArText
    data object ArErrorAppTooOld : ArText
    data object ArErrorCameraUnavailable : ArText
    data object ArErrorCameraDisabled : ArText
    data object ArErrorStartFailed : ArText
    data object ArErrorDisplayFailed : ArText
    data object ArErrorTrackingUnrecoverable : ArText
    data object ArErrorTrackingInterrupted : ArText

    data object ArPlaceWaitTracking : ArText
    data object ArPlaceNoSurface : ArText
    data object ArPlaceSurfaceLost : ArText
    data object ArPlaceLimitReached : ArText
    data object ArPlaceSurfaceChanged : ArText
    data class ArPlaceMaxPoints(val maxPoints: Int) : ArText

    data object ArTrackingLight : ArText
    data object ArTrackingMotion : ArText
    data object ArTrackingFeatures : ArText
    data object ArTrackingCameraBusy : ArText
    data object ArTrackingBadState : ArText

    data object MeasureNoticePausedReady : ArText
    data object MeasureNoticePausedAim : ArText
    data object MeasureNoticeOutsideView : ArText
    data object MeasureNoticeBehindControls : ArText
    data object MeasureNoticeOverlap : ArText
    data object MeasureNoticeEdgeOn : ArText

    data class MeasureGuideMovePoint(val pointNumber: Int) : ArText
    data object MeasureGuideAreaClosed : ArText
    data object MeasureHintCloseArea : ArText
    data object MeasureGuideFindSurface : ArText
    data object MeasureGuideDistancesDone : ArText
    data class MeasureGuideDistanceEnd(val distanceNumber: Int) : ArText
    data object MeasureGuideReady : ArText
    data object MeasureGuideStart : ArText
    data object MeasureGuideAngleVertex : ArText
    data object MeasureGuideAngleArm : ArText
    data object MeasureGuideAreaCorner : ArText
    data object MeasureGuideNext : ArText

    data object HistoryChooseLimitFirst : ArText
    data object HistoryUpdateFailed : ArText
    data object MeasureSaveFailed : ArText
    data class MeasureSaved(val formatted: String) : ArText
    data object ShareCopied : ArText
    data object ShareClipLabel : ArText
    data object MeasureDefaultName : ArText
    data object DevPracticeName : ArText
}
