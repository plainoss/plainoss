package app.plainoss.arruler.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Density
import app.plainoss.arruler.core.AngleUnit
import app.plainoss.arruler.core.DistanceUnit
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.MeasurementRecord

/**
 * A platform without a camera, for previews and UI tests: history lives in memory and the AR
 * session only records calls. Tests pass their own [store] and [sharing] to steer it.
 */
@Stable
internal class StaticPlatform(
    override val store: MemoryMeasurementStore = MemoryMeasurementStore(),
    override val sharing: RecordingSharing = RecordingSharing(),
    override val developerTools: Boolean = true,
    private val cameraPermission: Boolean = false,
) : RulerPlatform {
    override val appName = "AR Ruler"
    override val ar = StaticArSession()
    var settingsOpened = 0
        private set

    @Composable
    override fun rememberCameraPermissionRequest(onResult: (Boolean) -> Unit): () -> Unit = { onResult(cameraPermission) }

    override fun openAppSettings() {
        settingsOpened++
    }
}

/** An AR session that never tracks; it records what the interface asked for. */
internal class StaticArSession : ArSession {
    override var mode = MeasurementMode.DISTANCE
    val calls = mutableListOf<String>()

    override fun requestAddPoint() { calls += "add" }
    override fun requestAddPoint(x: Float, y: Float) { calls += "add:$x,$y" }
    override fun closeArea() { calls += "closeArea" }
    override fun undo() { calls += "undo" }
    override fun clear() { calls += "clear" }
    override fun restoreCleared() { calls += "restoreCleared" }
    override fun requestSelectPoint(index: Int) { calls += "select:$index" }
    override fun requestCancelSelection() { calls += "cancelSelection" }
    override fun requestCapture(callback: (Result<ArCapture>) -> Unit) {
        callback(Result.failure(IllegalStateException("No camera")))
    }
    override fun cancelCapture() = Unit

    @Composable
    override fun CameraView(modifier: Modifier) = Unit
}

/**
 * History and preferences in memory, with the same limits as the app's store. Photos are
 * [photos] by record ID; captures are not rendered, so saved records keep whatever photo was set.
 */
internal class MemoryMeasurementStore(
    history: List<MeasurementRecord> = emptyList(),
    limit: Int? = MeasurementStore.DEFAULT_RECORDS,
    val photos: MutableMap<String, ImageBitmap> = mutableMapOf(),
) : MeasurementStore {
    private var records = history
    private var chosenLimit = limit

    override val needsHistoryLimitChoice: Boolean
        get() = chosenLimit == null && records.size > MeasurementStore.DEFAULT_RECORDS
    override val historyLimit: Int
        get() = chosenLimit ?: MeasurementStore.DEFAULT_RECORDS
    override var unit = DistanceUnit.METERS
    override var angleUnit = AngleUnit.DEGREES
    override var permissionAsked = false

    override fun loadHistory(): List<MeasurementRecord> = records

    override fun saveHistory(records: List<MeasurementRecord>, limit: Int?): List<MeasurementRecord> {
        require(limit == null || limit in MeasurementStore.HISTORY_LIMITS)
        val preserveLegacy = limit == null && needsHistoryLimitChoice
        val retained = records.take(if (preserveLegacy) MeasurementStore.MAX_RECORDS else limit ?: historyLimit)
        if (!preserveLegacy) chosenLimit = limit ?: historyLimit
        this.records = retained
        photos.keys.retainAll(retained.filter { it.hasPhoto }.map { it.id }.toSet())
        return retained
    }

    override suspend fun saveMeasurement(
        record: MeasurementRecord,
        capture: ArCapture?,
        density: Density,
        history: List<MeasurementRecord>,
        limit: Int,
    ): List<MeasurementRecord> = saveHistory(listOf(record) + history, limit)

    override fun loadPhotoImage(id: String, maxSize: Int): ImageBitmap? = photos[id]
}

/** Records shared and copied text; [photoError] makes photo sharing fail. */
internal class RecordingSharing(var photoError: Throwable? = null) : MeasurementSharing {
    val copied = mutableListOf<String>()
    val shared = mutableListOf<String>()
    val sharedPhotos = mutableListOf<MeasurementRecord>()

    override fun copyText(text: String, label: String) { copied += text }
    override fun shareText(text: String, chooserTitle: String) { shared += text }
    override suspend fun sharePhoto(record: MeasurementRecord) {
        photoError?.let { throw it }
        sharedPhotos += record
    }
}
