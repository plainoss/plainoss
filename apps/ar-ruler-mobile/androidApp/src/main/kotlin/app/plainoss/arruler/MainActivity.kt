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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import app.plainoss.arruler.ar.ArController
import app.plainoss.arruler.ar.ArFrame
import app.plainoss.arruler.platform.AndroidMeasurementStore
import app.plainoss.arruler.platform.AndroidRulerPlatform
import app.plainoss.arruler.platform.LocalRulerPlatform
import app.plainoss.arruler.ui.RulerApp

class MainActivity : ComponentActivity() {
    private lateinit var controller: ArController
    private var frame by mutableStateOf(ArFrame())
    private var cameraGranted by mutableStateOf(false)
    private var practice by mutableStateOf(false)
    private var activityResumed = false
    private var cameraError by mutableStateOf<UiText?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val skipInitialPermissionPrompt = BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_UITEST_SKIP_PERMISSION_PROMPT, false)
        if (BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_UITEST_PRACTICE, false)) {
            practice = true
        }
        cameraGranted = hasCameraPermission()
        controller =
            ArController(this).apply {
                onFrame = { frame = it }
                onError = {
                    cameraError = it
                    updateKeepScreenOn()
                }
                onPointAdded = {
                    window.decorView.performHapticFeedback(
                        android.view.HapticFeedbackConstants.CONTEXT_CLICK
                    )
                }
            }
        val platform = AndroidRulerPlatform(this, controller, AndroidMeasurementStore(this))
        setContent {
            CompositionLocalProvider(LocalRulerPlatform provides platform) {
                RulerApp(
                    frame = frame,
                    cameraGranted = cameraGranted,
                    cameraError = cameraError,
                    practiceEnabled = practice,
                    onPermissionResult = { granted ->
                        cameraGranted = granted
                        if (granted) startCamera(retry = true)
                        updateKeepScreenOn()
                    },
                    onPracticeChange = { enabled ->
                        val developerPractice = BuildConfig.DEBUG && enabled
                        if (developerPractice != practice) {
                            controller.clear()
                            frame = ArFrame()
                            practice = developerPractice
                            if (developerPractice) controller.pause() else startCamera(retry = true)
                            updateKeepScreenOn()
                        }
                    },
                    onRetryCamera = { startCamera(retry = true) },
                    skipInitialPermissionPrompt = skipInitialPermissionPrompt,
                )
            }
        }
    }

    private fun hasCameraPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun startCamera(retry: Boolean = false) {
        if (cameraGranted && !practice && activityResumed && (cameraError == null || retry)) {
            cameraError = null
            controller.resume()
            updateKeepScreenOn()
        }
    }

    private fun updateKeepScreenOn() {
        val keepOn = activityResumed && cameraGranted && !practice && cameraError == null
        if (keepOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        val previouslyGranted = cameraGranted
        val skipInitialPermissionPrompt = BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_UITEST_SKIP_PERMISSION_PROMPT, false)
        if (BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_UITEST_PRACTICE, false)) {
            practice = true
        }
        cameraGranted = hasCameraPermission()
        startCamera(retry = cameraGranted && !previouslyGranted)
        updateKeepScreenOn()
    }

    override fun onPause() {
        activityResumed = false
        updateKeepScreenOn()
        controller.pause()
        super.onPause()
    }

    override fun onDestroy() {
        controller.destroy()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_UITEST_SKIP_PERMISSION_PROMPT = "uitest_skip_permission_prompt"
        const val EXTRA_UITEST_PRACTICE = "uitest_practice"
    }
}
