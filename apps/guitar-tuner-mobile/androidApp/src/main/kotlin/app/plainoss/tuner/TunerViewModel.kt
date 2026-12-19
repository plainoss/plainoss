package app.plainoss.tuner

import android.app.Application
import android.media.AudioManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.plainoss.tuner.audio.AndroidAudioInput
import app.plainoss.tuner.audio.AndroidTonePlayer
import app.plainoss.tuner.data.DataStoreSettingsStore
import app.plainoss.tuner.state.TunerController

/** Holds the shared [TunerController] across configuration changes. */
class TunerViewModel(app: Application) : AndroidViewModel(app) {
    private val audioManager = app.getSystemService(AudioManager::class.java)
    private val audio = AndroidAudioInput(audioManager)
    private val tones = AndroidTonePlayer(audio.sampleRate)

    val controller = TunerController(
        audio = audio,
        tones = tones,
        store = DataStoreSettingsStore(app),
        scope = viewModelScope,
    )

    override fun onCleared() {
        controller.stopListening()
        tones.stop()
    }
}
