package app.plainoss.suntracker.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.IOException
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import app.plainoss.suntracker.core.LengthUnit
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import okio.Path.Companion.toPath

/** File name of the settings store; Android keeps it at `files/datastore/sun_tracker.preferences_pb`, iOS at `<Application Support>/sun_tracker.preferences_pb`. */
const val SETTINGS_FILE_NAME = "sun_tracker.preferences_pb"

/**
 * Opens a [PlaceStore] backed by DataStore Preferences at [path], an absolute path ending in [SETTINGS_FILE_NAME].
 * A damaged file is replaced with defaults instead of crashing every launch. Create one per process.
 */
fun openPlaceStore(path: String): PlaceStore = DataStorePlaceStore(settingsDataStore(path))

internal fun settingsDataStore(path: String): DataStore<Preferences> = PreferenceDataStoreFactory.createWithPath(
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
    produceFile = { path.toPath() },
)

/** What the app remembers between launches. Everything stays on the device. */
data class SavedSettings(
    val lastPlace: Place? = null,
    val recents: List<Place> = emptyList(),
    val favorites: List<Place> = emptyList(),
    val poleHeightMeters: Double? = null,
    val unit: LengthUnit? = null,
    val mapStyle: MapStyle? = null,
)

/** Tab-separated, one place per line; names never contain tabs or newlines after [clean]. */
internal object PlaceCodec {
    fun encode(place: Place): String = listOf(
        clean(place.name), clean(place.detail), place.point.latitude.toString(), place.point.longitude.toString(), place.zoneId,
    ).joinToString("\t")

    fun decode(line: String): Place? {
        val parts = line.split('\t')
        if (parts.size != 5) return null
        val lat = parts[2].toDoubleOrNull() ?: return null
        val lon = parts[3].toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0 || parts[4].isBlank()) return null
        return Place(parts[0], parts[1], GeoPoint(lat, lon), parts[4])
    }

    fun encodeList(places: List<Place>): String = places.joinToString("\n") { encode(it) }
    fun decodeList(text: String?): List<Place> = text.orEmpty().lineSequence().mapNotNull { decode(it) }.toList()

    private fun clean(text: String) = text.replace(Regex("[\\t\\n\\r]+"), " ").trim()
}

/** Persistence contract for saved places, pole height, unit, and map style. */
interface PlaceStore {
    val settings: Flow<SavedSettings>

    suspend fun load(): SavedSettings
    suspend fun rememberPlace(place: Place)
    suspend fun toggleFavorite(place: Place)
    suspend fun removeRecent(place: Place)
    suspend fun savePole(meters: Double, unit: LengthUnit)
    suspend fun saveMapStyle(style: MapStyle)
}

internal class DataStorePlaceStore(private val store: DataStore<Preferences>) : PlaceStore {
    private object Keys {
        val last = stringPreferencesKey("last_place")
        val recents = stringPreferencesKey("recent_places")
        val favorites = stringPreferencesKey("favorite_places")
        val pole = doublePreferencesKey("pole_height_m")
        val unit = stringPreferencesKey("length_unit")
        val mapStyle = stringPreferencesKey("map_style")
    }

    override val settings: Flow<SavedSettings> = store.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { p ->
            SavedSettings(
                lastPlace = p[Keys.last]?.let(PlaceCodec::decode),
                recents = PlaceCodec.decodeList(p[Keys.recents]),
                favorites = PlaceCodec.decodeList(p[Keys.favorites]),
                poleHeightMeters = p[Keys.pole],
                unit = p[Keys.unit]?.let { name -> LengthUnit.entries.firstOrNull { it.name == name } },
                mapStyle = MapStyle.fromName(p[Keys.mapStyle]),
            )
        }

    override suspend fun load(): SavedSettings = settings.first()

    override suspend fun rememberPlace(place: Place) {
        store.edit { p ->
            p[Keys.last] = PlaceCodec.encode(place)
            val recents = listOf(place) + PlaceCodec.decodeList(p[Keys.recents]).filterNot { it.key == place.key }
            p[Keys.recents] = PlaceCodec.encodeList(recents.take(MAX_RECENTS))
        }
    }

    override suspend fun toggleFavorite(place: Place) {
        store.edit { p ->
            val current = PlaceCodec.decodeList(p[Keys.favorites])
            val next = if (current.any { it.key == place.key }) current.filterNot { it.key == place.key } else current + place
            p[Keys.favorites] = PlaceCodec.encodeList(next)
        }
    }

    override suspend fun removeRecent(place: Place) {
        store.edit { p ->
            p[Keys.recents] = PlaceCodec.encodeList(PlaceCodec.decodeList(p[Keys.recents]).filterNot { it.key == place.key })
        }
    }

    override suspend fun savePole(meters: Double, unit: LengthUnit) {
        store.edit { p ->
            p[Keys.pole] = meters
            p[Keys.unit] = unit.name
        }
    }

    override suspend fun saveMapStyle(style: MapStyle) {
        store.edit { it[Keys.mapStyle] = style.name }
    }

    private companion object {
        const val MAX_RECENTS = 8
    }
}

/** In-memory [PlaceStore] for previews, tests, and snapshots. */
class InMemoryPlaceStore(initial: SavedSettings = SavedSettings()) : PlaceStore {
    private val state = MutableStateFlow(initial)
    override val settings: Flow<SavedSettings> = state

    override suspend fun load(): SavedSettings = state.value

    override suspend fun rememberPlace(place: Place) {
        state.update { s ->
            val recents = (listOf(place) + s.recents.filterNot { it.key == place.key }).take(8)
            s.copy(lastPlace = place, recents = recents)
        }
    }

    override suspend fun toggleFavorite(place: Place) {
        state.update { s ->
            val next = if (s.favorites.any { it.key == place.key }) {
                s.favorites.filterNot { it.key == place.key }
            } else {
                s.favorites + place
            }
            s.copy(favorites = next)
        }
    }

    override suspend fun removeRecent(place: Place) {
        state.update { s -> s.copy(recents = s.recents.filterNot { it.key == place.key }) }
    }

    override suspend fun savePole(meters: Double, unit: LengthUnit) {
        state.update { it.copy(poleHeightMeters = meters, unit = unit) }
    }

    override suspend fun saveMapStyle(style: MapStyle) {
        state.update { it.copy(mapStyle = style) }
    }
}
