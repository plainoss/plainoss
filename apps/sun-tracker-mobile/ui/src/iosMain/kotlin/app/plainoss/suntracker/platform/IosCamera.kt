package app.plainoss.suntracker.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import app.plainoss.suntracker.ui.ar.CameraAccess
import app.plainoss.suntracker.ui.ar.CameraFrame
import app.plainoss.suntracker.ui.ar.CameraOptics
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureDevicePositionBack
import platform.AVFoundation.AVCaptureDeviceTypeBuiltInWideAngleCamera
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureSessionPresetPhoto
import platform.AVFoundation.AVCaptureSessionRuntimeErrorNotification
import platform.AVFoundation.AVCaptureSessionWasInterruptedNotification
import platform.AVFoundation.AVCaptureVideoOrientationLandscapeLeft
import platform.AVFoundation.AVCaptureVideoOrientationLandscapeRight
import platform.AVFoundation.AVCaptureVideoOrientationPortrait
import platform.AVFoundation.AVCaptureVideoOrientationPortraitUpsideDown
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.defaultDeviceWithDeviceType
import platform.AVFoundation.requestAccessForMediaType
import platform.CoreGraphics.CGRectZero
import platform.CoreMedia.CMVideoFormatDescriptionGetDimensions
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.QuartzCore.CATransaction
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIInterfaceOrientationLandscapeLeft
import platform.UIKit.UIInterfaceOrientationLandscapeRight
import platform.UIKit.UIInterfaceOrientationPortraitUpsideDown
import platform.UIKit.UIView
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create
import kotlin.math.PI
import kotlin.math.tan

/** The back camera through AVFoundation, with the iOS permission flow. */
@OptIn(ExperimentalForeignApi::class)
internal class IosCamera : CameraPlatform {
    private fun backCamera(): AVCaptureDevice? =
        AVCaptureDevice.defaultDeviceWithDeviceType(AVCaptureDeviceTypeBuiltInWideAngleCamera, AVMediaTypeVideo, AVCaptureDevicePositionBack)

    private fun status() = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)

    override fun initialAccess(): CameraAccess = when {
        backCamera() == null -> CameraAccess.NoCamera
        status() == AVAuthorizationStatusAuthorized -> CameraAccess.Granted
        status() == AVAuthorizationStatusNotDetermined -> CameraAccess.NeedsExplanation
        // Denied or restricted: iOS never asks again, only the Settings app can grant it.
        else -> CameraAccess.Blocked
    }

    override fun hasPermission(): Boolean = status() == AVAuthorizationStatusAuthorized

    @Composable
    override fun rememberPermissionRequest(onResult: (CameraAccess) -> Unit): () -> Unit {
        val currentOnResult by rememberUpdatedState(onResult)
        return remember {
            {
                AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
                    dispatch_async(dispatch_get_main_queue()) {
                        currentOnResult(if (granted) CameraAccess.Granted else CameraAccess.Blocked)
                    }
                }
            }
        }
    }

    override fun openAppSettings() {
        val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
        UIApplication.sharedApplication.openURL(url, emptyMap<Any?, Any>(), null)
    }

    @Composable
    override fun Preview(onFrame: (CameraFrame) -> Unit, onUnavailable: () -> Unit, modifier: Modifier) {
        val currentOnFrame by rememberUpdatedState(onFrame)
        val currentOnUnavailable by rememberUpdatedState(onUnavailable)
        val view = remember { CameraPreviewView() }

        DisposableEffect(view) {
            val session = startSession(view, onFrame = { currentOnFrame(it) })
            if (session == null) {
                currentOnUnavailable()
                return@DisposableEffect onDispose { }
            }
            // "In use by another app", interruptions and hardware failures arrive as notifications, not exceptions.
            val center = NSNotificationCenter.defaultCenter
            val observers = listOf(
                AVCaptureSessionRuntimeErrorNotification,
                AVCaptureSessionWasInterruptedNotification,
            ).map { name ->
                center.addObserverForName(
                    name,
                    session,
                    NSOperationQueue.mainQueue,
                ) { _ -> currentOnUnavailable() }
            }
            onDispose {
                observers.forEach { center.removeObserver(it) }
                view.previewLayer.session = null
                dispatch_async(sessionQueue) { session.stopRunning() }
            }
        }

        UIKitView(
            factory = { view },
            modifier = modifier,
            properties = UIKitInteropProperties(interactionMode = null),
        )
    }

    private fun startSession(view: CameraPreviewView, onFrame: (CameraFrame) -> Unit): AVCaptureSession? {
        val device = backCamera() ?: return null
        val input = AVCaptureDeviceInput.deviceInputWithDevice(device, null) ?: return null
        val session = AVCaptureSession()
        session.beginConfiguration()
        val added = try {
            // The photo preset streams the full 4:3 sensor, the widest view for the overlay.
            if (session.canSetSessionPreset(AVCaptureSessionPresetPhoto)) session.sessionPreset = AVCaptureSessionPresetPhoto
            if (!session.canAddInput(input)) {
                false
            } else {
                session.addInput(input)
                true
            }
        } finally {
            session.commitConfiguration()
        }
        if (!added) return null
        view.previewLayer.session = session
        onFrame(frameFor(device))
        dispatch_async(sessionQueue) { session.startRunning() }
        return session
    }

    /**
     * iOS reports the horizontal field of view of the active format rather than focal length and
     * sensor size, so this builds equivalent optics: a nominal focal length with the sensor size
     * that gives that field of view. The sensor is landscape and turned 90° for portrait, like Android's.
     */
    private fun frameFor(device: AVCaptureDevice): CameraFrame {
        val format = device.activeFormat
        val (width, height) = CMVideoFormatDescriptionGetDimensions(format.formatDescription).useContents { width.toDouble() to height.toDouble() }
        val fov = format.videoFieldOfView.toDouble()
        if (width <= 0 || height <= 0) return CameraFrame(null, DEFAULT_STREAM_ASPECT)
        val aspect = maxOf(width, height) / minOf(width, height)
        if (fov <= 0.0 || fov >= 180.0) return CameraFrame(null, aspect)
        val sensorWidth = 2 * NOMINAL_FOCAL_MM * tan(fov / 2 * PI / 180)
        val optics = CameraOptics(
            focalLengthMm = NOMINAL_FOCAL_MM,
            sensorWidthMm = sensorWidth,
            sensorHeightMm = sensorWidth / aspect,
            sensorOrientation = 90,
        )
        return CameraFrame(optics, aspect)
    }

    private companion object {
        const val NOMINAL_FOCAL_MM = 4.0
        const val DEFAULT_STREAM_ASPECT = 4.0 / 3.0
        val sessionQueue = dispatch_queue_create("app.plainoss.suntracker.camera", null)
    }
}

/** Hosts the preview layer, filling the view like CameraX's FILL_CENTER and following the interface rotation. */
@OptIn(ExperimentalForeignApi::class)
private class CameraPreviewView : UIView(frame = CGRectZero.readValue()) {
    val previewLayer = AVCaptureVideoPreviewLayer().apply { videoGravity = AVLayerVideoGravityResizeAspectFill }

    init {
        layer.addSublayer(previewLayer)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        previewLayer.frame = bounds
        CATransaction.commit()
        @Suppress("DEPRECATION")
        previewLayer.connection?.let { connection ->
            if (connection.isVideoOrientationSupported()) {
                connection.videoOrientation = when (window?.windowScene?.interfaceOrientation) {
                    UIInterfaceOrientationLandscapeLeft -> AVCaptureVideoOrientationLandscapeLeft
                    UIInterfaceOrientationLandscapeRight -> AVCaptureVideoOrientationLandscapeRight
                    UIInterfaceOrientationPortraitUpsideDown -> AVCaptureVideoOrientationPortraitUpsideDown
                    else -> AVCaptureVideoOrientationPortrait
                }
            }
        }
    }
}
