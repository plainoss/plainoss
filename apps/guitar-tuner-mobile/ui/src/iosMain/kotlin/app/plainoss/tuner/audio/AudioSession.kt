package app.plainoss.tuner.audio

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionAllowBluetoothA2DP
import platform.AVFAudio.AVAudioSessionCategoryOptionDefaultToSpeaker
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionModeMeasurement
import platform.AVFAudio.AVAudioSessionRecordPermissionDenied
import platform.AVFAudio.AVAudioSessionRecordPermissionGranted
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.setActive
import platform.AVFAudio.setPreferredSampleRate
import platform.Foundation.NSError
import platform.Foundation.NSLock

/**
 * The app's one audio session: play and record in measurement mode, which turns off the
 * automatic gain and voice processing that bend pitch readings. Output goes to the loudspeaker
 * (not the earpiece) so reference tones are audible.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal object AudioSession {
    enum class Permission { Undetermined, Granted, Denied }

    private val lock = NSLock()
    private var shouldBeActive = false

    val permission: Permission
        get() = when (AVAudioSession.sharedInstance().recordPermission) {
            AVAudioSessionRecordPermissionGranted -> Permission.Granted
            AVAudioSessionRecordPermissionDenied -> Permission.Denied
            else -> Permission.Undetermined
        }

    /** Shows the system prompt if not asked yet; [onResult] may run on any thread. */
    fun requestPermission(onResult: (Boolean) -> Unit) {
        AVAudioSession.sharedInstance().requestRecordPermission { granted -> onResult(granted) }
    }

    /** Configures and activates the session; idempotent. Throws if the system refuses. */
    fun activate() = locked {
        shouldBeActive = true
        memScoped {
            val session = AVAudioSession.sharedInstance()
            val error = alloc<ObjCObjectVar<NSError?>>()
            val options = AVAudioSessionCategoryOptionDefaultToSpeaker or AVAudioSessionCategoryOptionAllowBluetoothA2DP
            if (session.category != AVAudioSessionCategoryPlayAndRecord || session.mode != AVAudioSessionModeMeasurement) {
                check(session.setCategory(AVAudioSessionCategoryPlayAndRecord, AVAudioSessionModeMeasurement, options, error.ptr)) {
                    "Audio session category: ${error.value?.localizedDescription}"
                }
                // A hint only: the tracker adapts to whatever rate the input reports.
                session.setPreferredSampleRate(48000.0, null)
            }
            check(session.setActive(true, error.ptr)) { "Audio session: ${error.value?.localizedDescription}" }
        }
    }

    /** Deactivates the session when backgrounded so other apps can use audio. */
    fun deactivate() = locked {
        shouldBeActive = false
        AVAudioSession.sharedInstance().setActive(
            false,
            withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation,
            error = null,
        )
    }

    /** Finishes deactivation after an async engine stop if backgrounding happened first. */
    fun deactivateIfBackgrounded() = locked {
        if (!shouldBeActive) {
            AVAudioSession.sharedInstance().setActive(
                false,
                withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation,
                error = null,
            )
        }
    }

    private inline fun <T> locked(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }
}
