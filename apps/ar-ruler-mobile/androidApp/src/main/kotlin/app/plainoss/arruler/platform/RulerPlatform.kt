package app.plainoss.arruler.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Density
import app.plainoss.arruler.ar.ArFrame
import app.plainoss.arruler.core.AngleUnit
import app.plainoss.arruler.core.DistanceUnit
import app.plainoss.arruler.core.MeasurementMode
import app.plainoss.arruler.core.MeasurementRecord

/**
 * What the shared interface needs from the operating system. The Android app implements it with
 * ARCore, SharedPreferences, app-private files and the Android sharesheet; the iOS app uses ARKit,
 * UserDefaults, app-private files and UIActivityViewController. Provided through [LocalRulerPlatform].
 */
@Stable
interface RulerPlatform {
    /** The app name for the header. */
    val appName: String

    /** True in development builds, which offer the practice canvas, presets and grid snapping. */
    val developerTools: Boolean

    /**
     * True when camera measurements depend on Google Play Services for AR, so settings show its
     * notice and Google's privacy policy. ARKit on iOS is part of the system and needs neither.
     */
    val usesGoogleArServices: Boolean
        get() = true

    val ar: ArSession
    val store: MeasurementStore
    val sharing: MeasurementSharing

    /** Returns a function that asks for camera access and reports whether it was granted. */
    @Composable
    fun rememberCameraPermissionRequest(onResult: (Boolean) -> Unit): () -> Unit

    /** Opens this app's page in the system settings, where a blocked permission can be granted. */
    fun openAppSettings()
}

/**
 * The world-tracking session behind the camera view. Calls come from the main thread; the
 * session reports [ArFrame] snapshots to the app, which passes them to the interface.
 */
@Stable
interface ArSession {
    /** The mode new points are placed in. */
    var mode: MeasurementMode

    /** Adds the surface under the center crosshair. */
    fun requestAddPoint()

    /** Adds the surface at [x], [y] in the camera view's physical pixels. */
    fun requestAddPoint(x: Float, y: Float)

    /** Closes the current polygon without adding a duplicate corner. */
    fun closeArea()

    fun undo()

    fun clear()

    /** Restores the points removed by the most recent [clear], if still available. */
    fun restoreCleared() {}

    fun requestSelectPoint(index: Int)

    fun requestCancelSelection()

    /**
     * Captures the next camera image with the frame it belongs to. [callback] runs once, on the
     * main thread, with a failure if the camera stops or changes before the image is ready.
     */
    fun requestCapture(callback: (Result<ArCapture>) -> Unit)

    /** Cancels a pending [requestCapture]; its callback then reports a failure. */
    fun cancelCapture()

    /** The live camera image, filling [modifier]; shown only while camera access is granted. */
    @Composable
    fun CameraView(modifier: Modifier)
}

/** A camera image and the measurement frame it shows; only the platform reads the pixels. */
interface ArCapture {
    val frame: ArFrame
}

/**
 * Saved measurements, their photos and the app's preferences. Calls may block on storage, so the
 * shared interface calls them off the main thread, except the preference properties.
 */
interface MeasurementStore {
    /** True for history saved before limits existed that is longer than the default limit. */
    val needsHistoryLimitChoice: Boolean

    val historyLimit: Int

    var unit: DistanceUnit

    var angleUnit: AngleUnit

    var permissionAsked: Boolean

    fun loadHistory(): List<MeasurementRecord>

    /** Saves [records], keeping at most [limit] (or the current limit), and deletes photos no record uses. */
    fun saveHistory(records: List<MeasurementRecord>, limit: Int? = null): List<MeasurementRecord>

    /**
     * Saves [record] in front of [history] with a photo of [capture] and the measurement drawn
     * on it at [density], or without a photo when [capture] is null. Photo and record are saved
     * together or not at all. Returns the history as saved.
     */
    suspend fun saveMeasurement(
        record: MeasurementRecord,
        capture: ArCapture?,
        density: Density,
        history: List<MeasurementRecord>,
        limit: Int,
    ): List<MeasurementRecord>

    /** The saved photo of a record, scaled to roughly [maxSize] pixels, or null when it is missing. */
    fun loadPhotoImage(id: String, maxSize: Int): ImageBitmap?

    companion object {
        const val MAX_RECORDS = 200
        const val DEFAULT_RECORDS = 20
        val HISTORY_LIMITS = listOf(20, 50, 100, 200)
    }
}

/** Copying and sharing results with other apps. */
interface MeasurementSharing {
    /** Copies [text] to the clipboard, naming the clip [label]. */
    fun copyText(text: String, label: String)

    /** Shares [text] through the system share sheet, titled [chooserTitle]. */
    fun shareText(text: String, chooserTitle: String)

    /** Shares the saved photo of [record]; throws when the photo cannot be shared. */
    suspend fun sharePhoto(record: MeasurementRecord)
}

val LocalRulerPlatform = staticCompositionLocalOf<RulerPlatform> { error("No RulerPlatform provided") }
