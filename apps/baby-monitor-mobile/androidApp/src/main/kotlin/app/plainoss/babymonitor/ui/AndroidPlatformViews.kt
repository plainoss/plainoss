package app.plainoss.babymonitor.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.plainoss.babymonitor.media.AndroidVideoHandle
import java.util.concurrent.Executors

/** Android views embedded in the shared UI: WebRTC video and the QR scanner. */
object AndroidPlatformViews : PlatformViews {

    @Composable
    override fun VideoView(
        handle: Any?,
        modifier: Modifier,
        onZoomChange: ((Float) -> Unit)?,
        resetZoomToken: Int,
        targetZoom: Float?,
    ) {
        val video = handle as? AndroidVideoHandle
        if (video == null) {
            Box(modifier)
            return
        }
        val latestZoomCallback by rememberUpdatedState(onZoomChange)
        key(video) {
            var viewRef by remember { mutableStateOf<ZoomableVideoView?>(null) }
            LaunchedEffect(resetZoomToken) {
                if (resetZoomToken > 0) viewRef?.setZoomCenter(targetZoom ?: 1f)
            }
            AndroidView(
                modifier = modifier,
                factory = { context ->
                    ZoomableVideoView(context, video.eglContext, video.mirror).also {
                        it.onZoomChange = { z -> latestZoomCallback?.invoke(z) }
                        video.attach(it)
                        viewRef = it
                    }
                },
                update = { view ->
                    view.onZoomChange = { z -> latestZoomCallback?.invoke(z) }
                },
                onRelease = { renderer ->
                    renderer.onZoomChange = null
                    video.detach(renderer)
                    renderer.release()
                    if (viewRef === renderer) viewRef = null
                },
            )
        }
    }

    @Composable
    override fun QrScanner(onResult: (String) -> Unit, modifier: Modifier) {
        val context = LocalContext.current
        // Re-checked on every resume, so granting the permission (prompted by the shared UI) starts the camera.
        var granted by remember { mutableStateOf(false) }
        LifecycleResumeEffect(Unit) {
            granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            onPauseOrDispose { }
        }
        if (!granted) {
            Box(modifier)
            return
        }
        val lifecycleOwner = LocalLifecycleOwner.current
        val latest by rememberUpdatedState(onResult)
        val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }

        DisposableEffect(lifecycleOwner) {
            val executor = Executors.newSingleThreadExecutor { Thread(it, "bm-qr") }
            val decoder = QrDecoder()
            val debouncer = QrDebouncer()
            val main = ContextCompat.getMainExecutor(context)
            var lastAttempt = 0L
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(ResolutionStrategy(android.util.Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                        .build(),
                )
                .build()
            analysis.setAnalyzer(executor) { image ->
                image.use {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastAttempt < MIN_ATTEMPT_MS) return@use
                    lastAttempt = now
                    val text = decodeImage(decoder, it) ?: return@use
                    if (debouncer.accept(text, now)) main.execute {
                        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) latest(text)
                    }
                }
            }
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            var provider: ProcessCameraProvider? = null
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                try {
                    provider = future.get().also {
                        it.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                    }
                } catch (e: Exception) {
                    // No back camera (some tablets, emulators): try any camera.
                    try {
                        provider = future.get().also { p ->
                            val selector = p.availableCameraInfos.firstOrNull()?.cameraSelector ?: throw e
                            p.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                        }
                    } catch (e2: Exception) {
                        Log.w("QrScanner", "camera unavailable", e2)
                    }
                }
            }, main)
            onDispose {
                provider?.unbind(preview, analysis)
                analysis.clearAnalyzer()
                executor.shutdown()
            }
        }
        AndroidView(factory = { previewView }, modifier = modifier)
    }

    private fun decodeImage(decoder: QrDecoder, image: ImageProxy): String? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
        // Y plane: one byte per pixel, but rows may be padded.
        val width = image.width
        val height = image.height
        if (plane.pixelStride != 1 || bytes.size < (height - 1) * plane.rowStride + width) return null
        return decoder.decode(bytes, width, height, plane.rowStride)
    }

    private const val MIN_ATTEMPT_MS = 150L
}
