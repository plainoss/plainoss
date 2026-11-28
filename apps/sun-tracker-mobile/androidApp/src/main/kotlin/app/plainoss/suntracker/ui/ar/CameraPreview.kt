package app.plainoss.suntracker.ui.ar

import android.hardware.camera2.CameraCharacteristics
import androidx.camera.camera2.interop.cameraCharacteristics
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation

/** What the overlay needs to know about the running camera to match its field of view. */
data class CameraFrame(val optics: CameraOptics?, val streamAspect: Double)

private const val DEFAULT_STREAM_ASPECT = 4.0 / 3.0

/**
 * Back-camera preview bound to the current lifecycle while this composable is shown, and
 * unbound as soon as it leaves (for example when switching tabs). Only call it once the
 * CAMERA permission is granted.
 *
 * @param onFrame receives the optics and stream shape once the camera is running.
 * @param onUnavailable called when there is no usable back camera.
 */
@Composable
fun CameraPreview(onFrame: (CameraFrame) -> Unit, onUnavailable: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnFrame by rememberUpdatedState(onFrame)
    val currentOnUnavailable by rememberUpdatedState(onUnavailable)
    val previewView = remember(context) {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }

    LaunchedEffect(lifecycleOwner, previewView) {
        val provider = try {
            ProcessCameraProvider.awaitInstance(context)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // CameraX could not initialise (no camera service, broken HAL): fall back to the drawn sky.
            currentOnUnavailable()
            return@LaunchedEffect
        }
        val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
        // "In use by another app" and open failures arrive as camera state, not exceptions.
        val stateObserver = Observer<CameraState> { state ->
            val error = state.error ?: return@Observer
            val inUse = error.code == CameraState.ERROR_CAMERA_IN_USE || error.code == CameraState.ERROR_MAX_CAMERAS_IN_USE
            if (inUse || error.type == CameraState.ErrorType.CRITICAL) currentOnUnavailable()
        }
        var camera: Camera? = null
        try {
            camera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview)
            camera.cameraInfo.cameraState.observe(lifecycleOwner, stateObserver)
            val crop = preview.resolutionInfo?.cropRect
            val aspect = crop?.takeIf { it.width() > 0 && it.height() > 0 }
                ?.let { max(it.width(), it.height()).toDouble() / min(it.width(), it.height()) }
                ?: DEFAULT_STREAM_ASPECT
            currentOnFrame(CameraFrame(readOptics(camera.cameraInfo), aspect))
            awaitCancellation()
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalArgumentException) {
            // No camera matches the back-camera selector.
            currentOnUnavailable()
        } catch (_: IllegalStateException) {
            // The camera is in use by another app or could not be opened.
            currentOnUnavailable()
        } finally {
            camera?.cameraInfo?.cameraState?.removeObserver(stateObserver)
            provider.unbind(preview)
        }
    }

    AndroidView(factory = { previewView }, modifier = modifier)
}

/** Reads focal length and active sensor size from Camera2; null when the camera does not report them. */
private fun readOptics(info: CameraInfo): CameraOptics? {
    val characteristics = info.cameraCharacteristics
    val focal = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull()
    val physical = characteristics.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
    if (focal == null || focal <= 0f || physical == null || physical.width <= 0f || physical.height <= 0f) return null
    // The physical size covers the full pixel array; only the active array is streamed.
    val pixels = characteristics.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
    val active = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
    val widthShare = if (pixels != null && active != null && pixels.width > 0) active.width().toDouble() / pixels.width else 1.0
    val heightShare = if (pixels != null && active != null && pixels.height > 0) active.height().toDouble() / pixels.height else 1.0
    return CameraOptics(
        focalLengthMm = focal.toDouble(),
        sensorWidthMm = physical.width * widthShare,
        sensorHeightMm = physical.height * heightShare,
        sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90,
    )
}
