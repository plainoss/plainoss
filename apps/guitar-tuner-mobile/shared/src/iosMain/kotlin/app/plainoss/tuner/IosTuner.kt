package app.plainoss.tuner

import app.plainoss.tuner.audio.AudioSession
import app.plainoss.tuner.audio.IosAudioInput
import app.plainoss.tuner.audio.IosTonePlayer
import app.plainoss.tuner.data.IosSettingsStore
import app.plainoss.tuner.state.MicAccess
import app.plainoss.tuner.state.TunerController
import app.plainoss.tuner.state.TunerStore
import app.plainoss.tuner.state.TunerUiAction
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.MainScope
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * Process-wide iOS entry point holding the single DataStore instance (`<Application Support>/tuner.preferences_pb`),
 * audio adapters, and [TunerStore].
 */
object IosTuner {
    private val settingsStore: IosSettingsStore by lazy { IosSettingsStore(settingsPath()) }
    private val audioInput: IosAudioInput by lazy { IosAudioInput() }
    private val tonePlayer: IosTonePlayer by lazy { IosTonePlayer() }

    val store: TunerStore by lazy {
        val scope = MainScope()
        TunerStore(
            controller = TunerController(
                audio = audioInput,
                tones = tonePlayer,
                store = settingsStore,
                scope = scope,
            ),
            scope = scope,
        )
    }

    fun micAccess(): MicAccess = AudioSession.micAccess()

    fun requestMicPermission(onResult: (Boolean) -> Unit) {
        AudioSession.requestPermission { granted ->
            dispatch_async(dispatch_get_main_queue()) {
                onResult(granted)
            }
        }
    }

    fun stopAndDeactivateAudio() {
        store.dispatch(TunerUiAction.StopListening)
        AudioSession.deactivate()
    }

    @OptIn(ExperimentalForeignApi::class)
    fun settingsPath(): String {
        val dir = NSFileManager.defaultManager.URLForDirectory(
            directory = NSApplicationSupportDirectory,
            inDomain = NSUserDomainMask,
            appropriateForURL = null,
            create = true,
            error = null,
        )
        return requireNotNull(dir?.URLByAppendingPathComponent("tuner.preferences_pb")?.path) {
            "No Application Support directory"
        }
    }
}
