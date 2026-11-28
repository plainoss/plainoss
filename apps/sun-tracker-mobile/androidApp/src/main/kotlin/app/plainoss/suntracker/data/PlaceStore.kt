package app.plainoss.suntracker.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.plainoss.suntracker.core.LengthUnit
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** A damaged settings file is replaced with defaults instead of crashing every launch. */
private val Context.settings: DataStore<Preferences> by preferencesDataStore(
    name = "sun_tracker",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** What the app remembers between launches. Everything stays on the device. */
data class SavedSettings(
    val lastPlace: Place?,
    val recents: List<Place>,
    val favorites: List<Place>,
    val poleHeightMeters: Double?,
    val unit: LengthUnit?,
    val mapStyle: MapStyle?,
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

class PlaceStore(private val context: Context) {
    private object Keys {
        val last = stringPreferencesKey("last_place")
        val recents = stringPreferencesKey("recent_places")
        val favorites = stringPreferencesKey("favorite_places")
        val pole = doublePreferencesKey("pole_height_m")
        val unit = stringPreferencesKey("length_unit")
        val mapStyle = stringPreferencesKey("map_style")
    }

    val settings: Flow<SavedSettings> = context.settings.data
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

    suspend fun load(): SavedSettings = settings.first()

    suspend fun rememberPlace(place: Place) {
        context.settings.edit { p ->
            p[Keys.last] = PlaceCodec.encode(place)
            val recents = listOf(place) + PlaceCodec.decodeList(p[Keys.recents]).filterNot { it.key == place.key }
            p[Keys.recents] = PlaceCodec.encodeList(recents.take(MAX_RECENTS))
        }
    }

    suspend fun toggleFavorite(place: Place) {
        context.settings.edit { p ->
            val current = PlaceCodec.decodeList(p[Keys.favorites])
            val next = if (current.any { it.key == place.key }) current.filterNot { it.key == place.key } else current + place
            p[Keys.favorites] = PlaceCodec.encodeList(next)
        }
    }

    suspend fun removeRecent(place: Place) {
        context.settings.edit { p ->
            p[Keys.recents] = PlaceCodec.encodeList(PlaceCodec.decodeList(p[Keys.recents]).filterNot { it.key == place.key })
        }
    }

    suspend fun savePole(meters: Double, unit: LengthUnit) {
        context.settings.edit { p ->
            p[Keys.pole] = meters
            p[Keys.unit] = unit.name
        }
    }

    suspend fun saveMapStyle(style: MapStyle) {
        context.settings.edit { it[Keys.mapStyle] = style.name }
    }

    private companion object {
        const val MAX_RECENTS = 8
    }
}
