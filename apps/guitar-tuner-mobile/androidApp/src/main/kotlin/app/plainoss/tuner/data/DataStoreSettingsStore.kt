package app.plainoss.tuner.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.plainoss.tuner.music.Tuning
import app.plainoss.tuner.music.TuningCodec
import app.plainoss.tuner.state.SettingsCodec
import app.plainoss.tuner.state.SettingsStore
import app.plainoss.tuner.state.TunerSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.retry
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.tunerStore by preferencesDataStore(
    name = "tuner",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

private val CUSTOM_TUNINGS = stringPreferencesKey("customTunings")

/** Settings and custom tunings in DataStore Preferences; stays on the device (backups are off). */
class DataStoreSettingsStore(context: Context) : SettingsStore {
    private val store = context.applicationContext.tunerStore

    // A transient read error is retried before falling back to defaults, so a hiccup does not
    // show the welcome screen and then overwrite real settings.
    private val prefs: Flow<Preferences> = store.data
        .retry(2) { e -> (e is IOException).also { if (it) delay(150) } }
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }

    override val settings: Flow<TunerSettings> = prefs.map { p ->
        SettingsCodec.decode(p.asMap().entries.mapNotNull { (k, v) -> (v as? String)?.let { k.name to it } }.toMap())
    }

    override val customTunings: Flow<List<Tuning>> = prefs.map { p -> TuningCodec.decode(p[CUSTOM_TUNINGS].orEmpty()) }

    override suspend fun saveSettings(settings: TunerSettings) {
        store.edit { p -> SettingsCodec.encode(settings).forEach { (k, v) -> p[stringPreferencesKey(k)] = v } }
    }

    override suspend fun saveCustomTunings(tunings: List<Tuning>) {
        store.edit { p -> p[CUSTOM_TUNINGS] = TuningCodec.encode(tunings) }
    }
}
