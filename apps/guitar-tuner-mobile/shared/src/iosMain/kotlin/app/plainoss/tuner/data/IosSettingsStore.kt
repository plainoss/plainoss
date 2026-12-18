package app.plainoss.tuner.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import app.plainoss.tuner.music.Tuning
import app.plainoss.tuner.music.TuningCodec
import app.plainoss.tuner.state.SettingsCodec
import app.plainoss.tuner.state.SettingsStore
import app.plainoss.tuner.state.TunerSettings
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retry
import okio.IOException
import okio.Path.Companion.toPath
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey

private val CUSTOM_TUNINGS = stringPreferencesKey("customTunings")

/**
 * Settings and custom tunings in a DataStore Preferences file at [path] (in Application
 * Support), excluded from iCloud/device backup and matching Android's keys.
 */
@OptIn(ExperimentalForeignApi::class)
internal class IosSettingsStore(private val path: String) : SettingsStore {
    private val store: DataStore<Preferences> = PreferenceDataStoreFactory.createWithPath(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { path.toPath() },
    )

    init {
        excludeFromBackup(path)
    }

    // Retry transient read errors before falling back to defaults, matching Android's DataStoreSettingsStore.
    private val prefs: Flow<Preferences> = store.data
        .retry(2) { e -> (e is IOException).also { if (it) delay(150) } }
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }

    override val settings: Flow<TunerSettings> = prefs.map { p ->
        SettingsCodec.decode(p.asMap().entries.mapNotNull { (k, v) -> (v as? String)?.let { k.name to it } }.toMap())
    }

    override val customTunings: Flow<List<Tuning>> = prefs.map { p -> TuningCodec.decode(p[CUSTOM_TUNINGS].orEmpty()) }

    override suspend fun saveSettings(settings: TunerSettings) {
        store.edit { p -> SettingsCodec.encode(settings).forEach { (k, v) -> p[stringPreferencesKey(k)] = v } }
        excludeFromBackup(path)
    }

    override suspend fun saveCustomTunings(tunings: List<Tuning>) {
        store.edit { p -> p[CUSTOM_TUNINGS] = TuningCodec.encode(tunings) }
        excludeFromBackup(path)
    }

    companion object {
        internal fun excludeFromBackup(filePath: String) {
            if (!NSFileManager.defaultManager.fileExistsAtPath(filePath)) return
            val url = NSURL.fileURLWithPath(filePath)
            url.setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
        }
    }
}
