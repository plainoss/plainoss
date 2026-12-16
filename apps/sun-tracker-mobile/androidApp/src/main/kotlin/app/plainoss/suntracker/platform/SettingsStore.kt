package app.plainoss.suntracker.platform

import android.content.Context
import app.plainoss.suntracker.data.PlaceStore
import app.plainoss.suntracker.data.SETTINGS_FILE_NAME
import app.plainoss.suntracker.data.openPlaceStore
import java.io.File

/** The app's one settings store; DataStore allows a single instance per file and process. */
object SettingsStore {
    @Volatile private var instance: PlaceStore? = null

    /** Same file as earlier releases (`files/datastore/sun_tracker.preferences_pb`), so saved places carry over. */
    fun get(context: Context): PlaceStore = instance ?: synchronized(this) {
        instance ?: openPlaceStore(File(context.applicationContext.filesDir, "datastore/$SETTINGS_FILE_NAME").absolutePath)
            .also { instance = it }
    }
}
