package app.plainoss.arruler.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Density
import app.plainoss.arruler.ar.ArFrame
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.MeasurementRecord
import app.plainoss.arruler.core.RulerStorage

@Stable
interface RulerPlatform {
    val appName: String
    val developerTools: Boolean
    val usesGoogleArServices: Boolean
        get() = true

    val ar: ArSession
    val store: MeasurementStore
    val sharing: MeasurementSharing

    @Composable
    fun rememberCameraPermissionRequest(onResult: (Boolean) -> Unit): () -> Unit

    fun openAppSettings()
}

@Stable
interface ArSession {
    var mode: MeasurementMode

    fun requestAddPoint()
    fun requestAddPoint(x: Float, y: Float)
    fun closeArea()
    fun undo()
    fun clear()
    fun requestSelectPoint(index: Int)
    fun requestCancelSelection()

    fun requestCapture(callback: (Result<ArCapture>) -> Unit)
    fun cancelCapture()

    @Composable
    fun CameraView(modifier: Modifier)
}

interface ArCapture {
    val frame: ArFrame
}

interface MeasurementStore : RulerStorage {
    suspend fun saveMeasurement(
        record: MeasurementRecord,
        capture: ArCapture?,
        density: Density,
        history: List<MeasurementRecord>,
        limit: Int,
    ): List<MeasurementRecord>

    fun loadPhotoImage(id: String, maxSize: Int): ImageBitmap?
}

interface MeasurementSharing {
    fun copyText(text: String, label: String)
    fun shareText(text: String, chooserTitle: String)
    suspend fun sharePhoto(record: MeasurementRecord)
}

val LocalRulerPlatform = staticCompositionLocalOf<RulerPlatform> { error("No RulerPlatform provided") }
