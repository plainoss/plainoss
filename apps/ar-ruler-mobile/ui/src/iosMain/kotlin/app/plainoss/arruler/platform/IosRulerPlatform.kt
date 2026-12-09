@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.plainoss.arruler.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import app.plainoss.arruler.ar.ArKitSession
import app.plainoss.arruler.core.MeasurementRecord
import app.plainoss.arruler.resources.*
import app.plainoss.arruler.ui.labelRes
import kotlin.experimental.ExperimentalNativeApi
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSBundle
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.timeIntervalSinceDate
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** The shared interface's view of iOS: ARKit, UserDefaults and files, and the share sheet. */
@Stable
class IosRulerPlatform(
    override val ar: ArKitSession,
    override val store: IosMeasurementStore,
    /** The view controller that presents share sheets. */
    presenter: () -> UIViewController?,
) : RulerPlatform {
    override val appName: String = bundleString("CFBundleDisplayName") ?: bundleString("CFBundleName") ?: "AR Ruler"

    /** Debug builds of the framework, as Xcode's Debug configuration builds them. */
    @OptIn(ExperimentalNativeApi::class)
    override val developerTools: Boolean = Platform.isDebugBinary

    override val usesGoogleArServices: Boolean = false

    override val sharing: MeasurementSharing = IosSharing(store, presenter)

    @Composable
    override fun rememberCameraPermissionRequest(onResult: (Boolean) -> Unit): () -> Unit {
        val current by rememberUpdatedState(onResult)
        return remember {
            {
                when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
                    AVAuthorizationStatusAuthorized -> current(true)
                    AVAuthorizationStatusNotDetermined ->
                        AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
                            dispatch_async(dispatch_get_main_queue()) { current(granted) }
                        }
                    // Denied or restricted: only Settings can change it.
                    else -> current(false)
                }
            }
        }
    }

    override fun openAppSettings() {
        val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
        UIApplication.sharedApplication.openURL(url, emptyMap<Any?, Any>(), null)
    }

    private fun bundleString(key: String): String? =
        (NSBundle.mainBundle.localizedInfoDictionary?.get(key) ?: NSBundle.mainBundle.objectForInfoDictionaryKey(key))
            as? String

    companion object {
        val cameraAuthorized: Boolean
            get() = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) == AVAuthorizationStatusAuthorized
    }
}

/** The general pasteboard and UIActivityViewController. */
private class IosSharing(
    private val store: IosMeasurementStore,
    private val presenter: () -> UIViewController?,
) : MeasurementSharing {
    override fun copyText(text: String, label: String) {
        UIPasteboard.generalPasteboard.string = text
    }

    override fun shareText(text: String, chooserTitle: String) {
        present(listOf(text))
    }

    @OptIn(ExperimentalUuidApi::class)
    override suspend fun sharePhoto(record: MeasurementRecord) {
        require(record.hasPhoto) { "This measurement has no photo" }
        // Resolved before the copy exists, so a failed lookup leaves no file behind.
        val caption = getString(Res.string.share_photo_text, record.label, getString(record.mode.labelRes), record.formatted)
        val path = withContext(Dispatchers.IO) {
            val directory = NSTemporaryDirectory() + "measurement-shares"
            val files = NSFileManager.defaultManager
            check(files.createDirectoryAtPath(directory, true, null, null)) { "Could not prepare photo sharing" }
            // Prune temp shares older than 24 h (matching Android) rather than wiping active shares.
            val now = NSDate()
            files.contentsOfDirectoryAtPath(directory, null)?.forEach { entry ->
                if (entry is String) {
                    val itemPath = "$directory/$entry"
                    val modified = files.attributesOfItemAtPath(itemPath, null)?.get(NSFileModificationDate) as? NSDate
                    if (modified != null && now.timeIntervalSinceDate(modified) > 86_400.0) {
                        files.removeItemAtPath(itemPath, null)
                    }
                }
            }
            val shareDirectory = "$directory/${Uuid.random()}"
            check(files.createDirectoryAtPath(shareDirectory, true, null, null)) { "Could not prepare photo sharing" }
            "$shareDirectory/${shareFileName(record.label)}.jpg".also { store.copyPhoto(record.id, it) }
        }
        present(listOf(NSURL.fileURLWithPath(path), caption))
    }

    private fun present(items: List<Any>) {
        val host = presenter() ?: return
        var top: UIViewController = host
        while (true) top = top.presentedViewController ?: break
        val sheet = UIActivityViewController(items, null)
        // iPad shows the sheet as a popover, which needs an anchor.
        sheet.popoverPresentationController?.let { popover ->
            popover.sourceView = top.view
            top.view.bounds.useContents {
                popover.sourceRect = CGRectMake(size.width / 2, size.height - 80.0, 1.0, 1.0)
            }
        }
        top.presentViewController(sheet, animated = true, completion = null)
    }

    private fun shareFileName(label: String): String =
        label.replace(Regex("[/\\\\:?*\"<>|\\p{Cntrl}]"), " ").trim().take(80).ifEmpty { "Measurement" }
}
