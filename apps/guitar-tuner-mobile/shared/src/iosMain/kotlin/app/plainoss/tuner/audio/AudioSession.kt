package app.plainoss.tuner.audio

import app.plainoss.tuner.state.MicAccess
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.AVFAudio.AVAudioApplication
import platform.AVFAudio.AVAudioApplicationRecordPermissionDenied
import platform.AVFAudio.AVAudioApplicationRecordPermissionGranted
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionAllowBluetoothA2DP
import platform.AVFAudio.AVAudioSessionCategoryOptionDefaultToSpeaker
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionModeDefault
import platform.AVFAudio.AVAudioSessionModeMeasurement
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.setActive
import platform.AVFAudio.setPreferredSampleRate
import platform.Foundation.NSError
import platform.Foundation.NSLock

/**
 * The app's audio session coordinator:
 * - `.playAndRecord` + `.measurement` while the tuner microphone is actively listening.
 * - `.playback` + `.default` when playing reference tones without an active microphone.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal object AudioSession {
    enum class Permission { Undetermined, Granted, Denied }

    private val lock = NSLock()
    private var shouldBeActive = false
    private var tuningActive = false

    val permission: Permission
        get() = when (AVAudioApplication.sharedInstance().recordPermission) {
            AVAudioApplicationRecordPermissionGranted -> Permission.Granted
            AVAudioApplicationRecordPermissionDenied -> Permission.Denied
            else -> Permission.Undetermined
        }

    fun micAccess(): MicAccess = when (permission) {
        Permission.Granted -> MicAccess.Granted
        Permission.Denied -> MicAccess.Blocked
        Permission.Undetermined -> MicAccess.CanAsk
    }

    /** Shows the system prompt if not asked yet; [onResult] may run on any thread. */
    fun requestPermission(onResult: (Boolean) -> Unit) {
        AVAudioApplication.requestRecordPermissionWithCompletionHandler { granted ->
            onResult(granted)
        }
    }

    /** Activates `.playAndRecord` + `.measurement` for live pitch tracking. */
    fun activateForTuning() = locked {
        shouldBeActive = true
        tuningActive = true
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

    /**
     * Activates `.playback` for reference tones when the microphone is idle; keeps `.playAndRecord`
     * intact if live tuning is active so reference plucks/lock sounds never interrupt the mic tap.
     */
    fun activateForPlayback() = locked {
        shouldBeActive = true
        memScoped {
            val session = AVAudioSession.sharedInstance()
            val error = alloc<ObjCObjectVar<NSError?>>()
            if (!tuningActive && (session.category != AVAudioSessionCategoryPlayback || session.mode != AVAudioSessionModeDefault)) {
                check(session.setCategory(AVAudioSessionCategoryPlayback, AVAudioSessionModeDefault, 0u, error.ptr)) {
                    "Audio playback category: ${error.value?.localizedDescription}"
                }
            }
            check(session.setActive(true, error.ptr)) { "Audio session: ${error.value?.localizedDescription}" }
        }
    }

    /** Marks mic tuning stopped and deactivates the session if backgrounded. */
    fun endTuning() = locked {
        tuningActive = false
        if (!shouldBeActive) {
            AVAudioSession.sharedInstance().setActive(
                false,
                withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation,
                error = null,
            )
        }
    }

    /** Deactivates the session when backgrounded so other apps can use audio. */
    fun deactivate() = locked {
        shouldBeActive = false
        tuningActive = false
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
