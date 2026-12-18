package app.plainoss.arruler

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.plainoss.arruler.ar.ArController
import app.plainoss.arruler.core.MeasurementRecord
import app.plainoss.arruler.core.MeasurementSnapshot
import app.plainoss.arruler.platform.AndroidMeasurementStore
import app.plainoss.arruler.platform.AndroidRulerPlatform
import app.plainoss.arruler.platform.ArCapture
import app.plainoss.arruler.platform.LocalRulerPlatform
import app.plainoss.arruler.state.RulerStore
import app.plainoss.arruler.state.RulerUiAction
import app.plainoss.arruler.state.RulerUiEffect
import app.plainoss.arruler.ui.RulerApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class MainActivity : ComponentActivity() {
    private lateinit var controller: ArController
    private lateinit var measurementStore: AndroidMeasurementStore
    private lateinit var store: RulerStore
    private var activityResumed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val granted = hasCameraPermission()
        measurementStore = AndroidMeasurementStore(this)
        controller =
            ArController(this).apply {
                onFrame = { store.dispatch(RulerUiAction.OnFrame(it)) }
                onError = { error ->
                    store.dispatch(
                        RulerUiAction.OnCameraError(
                            error = error,
                            unauthorized = error is app.plainoss.arruler.core.ArText.ArErrorCameraDisabled,
                        )
                    )
                }
                onPointAdded = {
                    window.decorView.performHapticFeedback(
                        android.view.HapticFeedbackConstants.CONTEXT_CLICK
                    )
                }
            }
        store = RulerStore(
            storage = measurementStore,
            developerTools = BuildConfig.DEBUG,
            initialCameraGranted = granted,
            ioDispatcher = Dispatchers.IO,
            scope = lifecycleScope,
        )
        val platform = AndroidRulerPlatform(this, controller, measurementStore)
        setContent {
            val state by store.state.collectAsStateWithLifecycle()
            val density = LocalDensity.current
            LaunchedEffect(store) {
                store.effects.collect { effect ->
                    when (effect) {
                        is RulerUiEffect.ArModeChanged -> controller.mode = effect.mode
                        RulerUiEffect.ArAddPointCenter -> controller.requestAddPoint()
                        is RulerUiEffect.ArAddPointAt -> controller.requestAddPoint(effect.x, effect.y)
                        RulerUiEffect.ArCloseArea -> controller.closeArea()
                        RulerUiEffect.ArUndo -> controller.undo()
                        RulerUiEffect.ArClear -> controller.clear()
                        is RulerUiEffect.ArSelectPoint -> controller.requestSelectPoint(effect.index)
                        RulerUiEffect.ArCancelSelection -> controller.requestCancelSelection()
                        RulerUiEffect.RetryCamera -> startCamera(retry = true)
                        RulerUiEffect.CaptureAndSave -> {
                            lifecycleScope.launch {
                                saveMeasurement(density)
                            }
                        }
                        is RulerUiEffect.SharePhoto -> {
                            lifecycleScope.launch {
                                try {
                                    platform.sharing.sharePhoto(effect.record)
                                    store.dispatch(RulerUiAction.SetSharingPhoto(false))
                                } catch (error: Exception) {
                                    if (error is CancellationException) throw error
                                    store.dispatch(RulerUiAction.SharePhotoFailed)
                                }
                            }
                        }
                        else -> Unit
                    }
                }
            }
            LaunchedEffect(state.isPractice) {
                if (state.isPractice) {
                    controller.clear()
                    controller.pause()
                } else {
                    startCamera(retry = true)
                }
            }
            CompositionLocalProvider(LocalRulerPlatform provides platform) {
                RulerApp(
                    state = state,
                    onAction = { action ->
                        store.dispatch(action)
                        if (action is RulerUiAction.OnPermissionResult && action.granted) {
                            startCamera(retry = true)
                        }
                    },
                    effects = store.effects,
                )
            }
        }
    }

    private suspend fun saveMeasurement(density: androidx.compose.ui.unit.Density) {
        val current = store.state.value
        val practice = current.isPractice
        val recordName = getString(if (practice) R.string.dev_practice_name else R.string.measure_default_name)
        val id = UUID.randomUUID().toString()
        try {
            val capture = if (practice) null else withTimeout(3_000) {
                suspendCancellableCoroutine<ArCapture> { continuation ->
                    controller.requestCapture { result ->
                        if (continuation.isActive) {
                            result.fold(
                                onSuccess = { continuation.resume(it) },
                                onFailure = { continuation.resumeWithException(it) },
                            )
                        }
                    }
                    continuation.invokeOnCancellation { controller.cancelCapture() }
                }
            }
            val capturedSnapshot = capture?.frame?.let {
                check(it.mode == current.snapshot.mode) { "Measurement changed" }
                MeasurementSnapshot(current.snapshot.mode, it.points, it.areaClosed)
            } ?: current.snapshot
            check(capturedSnapshot.canSave) { "Measurement is incomplete" }
            val record = MeasurementRecord(
                id = id,
                timestamp = System.currentTimeMillis(),
                mode = capturedSnapshot.mode,
                value = capturedSnapshot.value,
                unit = current.unit,
                angleUnit = current.angleUnit,
                points = capturedSnapshot.points.toList(),
                label = recordName,
                hasPhoto = capture != null,
            )
            val retained = measurementStore.saveMeasurement(
                record = record,
                capture = capture,
                density = density,
                history = current.history,
                limit = current.historyLimit,
            )
            store.dispatch(RulerUiAction.SaveSucceeded(retained, record.formatted))
        } catch (error: Exception) {
            if (error is CancellationException && error !is TimeoutCancellationException) throw error
            store.dispatch(RulerUiAction.SaveFailed)
        }
    }

    private fun hasCameraPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun startCamera(retry: Boolean = false) {
        val current = store.state.value
        if (current.cameraGranted && !current.isPractice && activityResumed && (current.cameraError == null || retry)) {
            store.dispatch(RulerUiAction.OnCameraError(null, unauthorized = false))
            controller.resume()
        }
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        val previouslyGranted = store.state.value.cameraGranted
        val granted = hasCameraPermission()
        store.dispatch(RulerUiAction.OnPermissionResult(granted = granted, asked = false))
        startCamera(retry = granted && !previouslyGranted)
    }

    override fun onPause() {
        activityResumed = false
        controller.pause()
        super.onPause()
    }

    override fun onDestroy() {
        controller.destroy()
        super.onDestroy()
    }
}
