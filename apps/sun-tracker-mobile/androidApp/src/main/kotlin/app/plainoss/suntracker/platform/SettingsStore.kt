package app.plainoss.suntracker.platform

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import app.plainoss.suntracker.data.SETTINGS_FILE_NAME
import app.plainoss.suntracker.data.settingsDataStore
import java.io.File

/** The app's one settings store; DataStore allows a single instance per file and process. */
object SettingsStore {
    @Volatile private var instance: DataStore<Preferences>? = null

    /** Same file as earlier releases (`files/datastore/sun_tracker.preferences_pb`), so saved places carry over. */
    fun get(context: Context): DataStore<Preferences> = instance ?: synchronized(this) {
        instance ?: settingsDataStore(File(context.applicationContext.filesDir, "datastore/$SETTINGS_FILE_NAME").absolutePath)
            .also { instance = it }
    }
}
