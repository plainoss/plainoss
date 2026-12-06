package app.plainoss.arruler.platform

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.core.net.toUri
import app.plainoss.arruler.BuildConfig
import app.plainoss.arruler.R
import app.plainoss.arruler.ar.ArController
import app.plainoss.arruler.core.MeasurementRecord
import app.plainoss.arruler.measurementImageShareIntent
import app.plainoss.arruler.resources.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString

/** The shared interface's view of Android, for one activity. */
@Stable
class AndroidRulerPlatform(
    private val activity: ComponentActivity,
    override val ar: ArController,
    override val store: AndroidMeasurementStore,
) : RulerPlatform {
    override val appName: String = activity.getString(R.string.app_name)
    override val developerTools: Boolean = BuildConfig.DEBUG
    override val sharing: MeasurementSharing = AndroidSharing(activity, store)

    @Composable
    override fun rememberCameraPermissionRequest(onResult: (Boolean) -> Unit): () -> Unit {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onResult)
        return remember(launcher) { { launcher.launch(Manifest.permission.CAMERA) } }
    }

    override fun openAppSettings() {
        activity.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${activity.packageName}".toUri())
        )
    }
}

/** The clipboard and the Android sharesheet. */
private class AndroidSharing(
    private val activity: ComponentActivity,
    private val store: AndroidMeasurementStore,
) : MeasurementSharing {
    override fun copyText(text: String, label: String) {
        (activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))
    }

    override fun shareText(text: String, chooserTitle: String) {
        activity.startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                },
                chooserTitle,
            )
        )
    }

    override suspend fun sharePhoto(record: MeasurementRecord) {
        val intent = withContext(Dispatchers.IO) { measurementImageShareIntent(activity, store, record) }
        activity.startActivity(Intent.createChooser(intent, getString(Res.string.share_photo_chooser)))
    }
}
