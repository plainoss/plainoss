package app.plainoss.arruler

import app.plainoss.arruler.ar.ArKitBridge
import app.plainoss.arruler.ar.ArKitSession
import app.plainoss.arruler.core.ArText
import app.plainoss.arruler.platform.IosMeasurementStore
import app.plainoss.arruler.state.RulerStore
import app.plainoss.arruler.state.RulerUiAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.MainScope
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusDenied
import platform.AVFoundation.AVAuthorizationStatusRestricted
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

enum class CameraAccess {
    GRANTED,
    NOT_DETERMINED,
    DENIED_OR_RESTRICTED,
}

/**
 * Process-wide iOS entry point holding [IosMeasurementStore], [RulerStore], and camera permission helpers.
 */
object IosRuler {
    val storage: IosMeasurementStore by lazy { IosMeasurementStore() }

    val store: RulerStore by lazy {
        val access = cameraAccess()
        RulerStore(
            storage = storage,
            developerTools = false,
            initialCameraGranted = access == CameraAccess.GRANTED,
            ioDispatcher = Dispatchers.IO,
            scope = MainScope(),
        ).also { rulerStore ->
            if (access == CameraAccess.DENIED_OR_RESTRICTED) {
                rulerStore.dispatch(
                    RulerUiAction.OnCameraError(
                        error = ArText.ArErrorCameraDisabled,
                        unauthorized = true,
                    )
                )
            }
        }
    }

    fun createSession(bridge: ArKitBridge): ArKitSession =
        ArKitSession(bridge).apply {
            onFrame = { frame ->
                store.dispatch(RulerUiAction.OnFrame(frame))
            }
            onError = { error, unauthorized ->
                store.dispatch(RulerUiAction.OnCameraError(error, unauthorized))
            }
        }

    fun cameraAccess(): CameraAccess =
        when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
            AVAuthorizationStatusAuthorized -> CameraAccess.GRANTED
            AVAuthorizationStatusDenied, AVAuthorizationStatusRestricted -> CameraAccess.DENIED_OR_RESTRICTED
            else -> CameraAccess.NOT_DETERMINED
        }

    fun requestCameraPermission(onResult: (Boolean) -> Unit) {
        AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
            dispatch_async(dispatch_get_main_queue()) {
                onResult(granted)
            }
        }
    }
}
