package app.plainoss.speedometer.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.IOException
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.plainoss.speedometer.core.SpeedUnit
import app.plainoss.speedometer.state.SpeedSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import okio.Path.Companion.toPath

/** File name of the settings store; the Android app keeps it at `files/datastore/speedometer.preferences_pb`. */
const val SETTINGS_FILE_NAME = "speedometer.preferences_pb"

/**
 * Opens the settings store at [path], an absolute path ending in [SETTINGS_FILE_NAME]. A damaged
 * file is replaced with defaults instead of crashing every launch. Create one per process.
 */
internal fun settingsDataStore(path: String): DataStore<Preferences> = PreferenceDataStoreFactory.createWithPath(
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
    produceFile = { path.toPath() },
)

/** Everything persisted between launches. */
data class StoredSettings(
    val speed: SpeedSettings,
    val app: AppSettings,
    /** Lifetime distance in meters. */
    val odometerM: Double,
)

/** Maps settings to and from DataStore preferences; pure, so it is unit tested without a device. */
internal object SettingsCodec {
    object Keys {
        val unit = stringPreferencesKey("unit")
        val limitMps = doublePreferencesKey("limit_mps")
        val alertVibrate = booleanPreferencesKey("alert_vibrate")
        val alertChime = booleanPreferencesKey("alert_chime")
        val autoTrip = booleanPreferencesKey("auto_trip")
        val autoPause = booleanPreferencesKey("auto_pause")
        val gaugeStyle = stringPreferencesKey("gauge_style")
        val speedOnly = booleanPreferencesKey("speed_only")
        val trueBlack = booleanPreferencesKey("true_black")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val hudBoost = booleanPreferencesKey("hud_boost")
        val saveHistory = booleanPreferencesKey("save_history")
        val floatShape = stringPreferencesKey("float_shape")
        val floatSize = stringPreferencesKey("float_size")
        val floatOpacity = floatPreferencesKey("float_opacity")
        val floatX = floatPreferencesKey("float_x")
        val floatY = floatPreferencesKey("float_y")
        val floatExplainerSeen = booleanPreferencesKey("float_explainer_seen")
        val hudHintSeen = booleanPreferencesKey("hud_hint_seen")
        val locationAsked = booleanPreferencesKey("location_asked")
        val notificationsAsked = booleanPreferencesKey("notifications_asked")
        val odometer = doublePreferencesKey("odometer_m")
    }

    /** Reads stored values; anything missing or invalid falls back to the defaults. */
    fun read(p: Preferences, defaultUnit: SpeedUnit): StoredSettings {
        val defaults = SpeedSettings()
        val app = AppSettings()
        return StoredSettings(
            speed = SpeedSettings(
                unit = p[Keys.unit]?.let { name -> SpeedUnit.entries.firstOrNull { it.name == name } } ?: defaultUnit,
                limitMps = p[Keys.limitMps]?.takeIf { it.isFinite() && it > 0 },
                alertVibrate = p[Keys.alertVibrate] ?: defaults.alertVibrate,
                alertChime = p[Keys.alertChime] ?: defaults.alertChime,
                autoTrip = p[Keys.autoTrip] ?: defaults.autoTrip,
                autoPause = p[Keys.autoPause] ?: defaults.autoPause,
            ),
            app = AppSettings(
                gaugeStyle = GaugeStyle.fromName(p[Keys.gaugeStyle]) ?: app.gaugeStyle,
                speedOnly = p[Keys.speedOnly] ?: app.speedOnly,
                trueBlack = p[Keys.trueBlack] ?: app.trueBlack,
                keepScreenOn = p[Keys.keepScreenOn] ?: app.keepScreenOn,
                hudBoost = p[Keys.hudBoost] ?: app.hudBoost,
                saveHistory = p[Keys.saveHistory] ?: app.saveHistory,
                floatShape = FloatShape.fromName(p[Keys.floatShape]) ?: app.floatShape,
                floatSize = FloatSize.fromName(p[Keys.floatSize]) ?: app.floatSize,
                floatOpacity = opacity(p[Keys.floatOpacity] ?: app.floatOpacity),
                floatX = p[Keys.floatX]?.let(::fraction),
                floatY = p[Keys.floatY]?.let(::fraction),
                floatExplainerSeen = p[Keys.floatExplainerSeen] ?: app.floatExplainerSeen,
                hudHintSeen = p[Keys.hudHintSeen] ?: app.hudHintSeen,
                locationAsked = p[Keys.locationAsked] ?: app.locationAsked,
                notificationsAsked = p[Keys.notificationsAsked] ?: app.notificationsAsked,
            ),
            odometerM = p[Keys.odometer]?.takeIf { it.isFinite() && it >= 0 } ?: 0.0,
        )
    }

    fun writeSpeed(p: MutablePreferences, s: SpeedSettings) {
        p[Keys.unit] = s.unit.name
        val limit = s.limitMps
        if (limit != null && limit.isFinite() && limit > 0) p[Keys.limitMps] = limit else p.remove(Keys.limitMps)
        p[Keys.alertVibrate] = s.alertVibrate
        p[Keys.alertChime] = s.alertChime
        p[Keys.autoTrip] = s.autoTrip
        p[Keys.autoPause] = s.autoPause
    }

    fun writeApp(p: MutablePreferences, a: AppSettings) {
        p[Keys.gaugeStyle] = a.gaugeStyle.name
        p[Keys.speedOnly] = a.speedOnly
        p[Keys.trueBlack] = a.trueBlack
        p[Keys.keepScreenOn] = a.keepScreenOn
        p[Keys.hudBoost] = a.hudBoost
        p[Keys.saveHistory] = a.saveHistory
        p[Keys.floatShape] = a.floatShape.name
        p[Keys.floatSize] = a.floatSize.name
        p[Keys.floatOpacity] = opacity(a.floatOpacity)
        val x = a.floatX?.let(::fraction)
        val y = a.floatY?.let(::fraction)
        if (x != null) p[Keys.floatX] = x else p.remove(Keys.floatX)
        if (y != null) p[Keys.floatY] = y else p.remove(Keys.floatY)
        p[Keys.floatExplainerSeen] = a.floatExplainerSeen
        p[Keys.hudHintSeen] = a.hudHintSeen
        p[Keys.locationAsked] = a.locationAsked
        p[Keys.notificationsAsked] = a.notificationsAsked
    }

    fun writeOdometer(p: MutablePreferences, meters: Double) {
        if (meters.isFinite() && meters >= 0) p[Keys.odometer] = meters
    }

    private fun opacity(value: Float): Float =
        if (value.isFinite()) value.coerceIn(AppSettings.MIN_FLOAT_OPACITY, 1f) else 1f

    private fun fraction(value: Float): Float? = value.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
}

/**
 * Settings, the odometer and one-time flags in a private DataStore. Everything stays on the
 * device (Android excludes it from backups, see data_extraction_rules). [defaultUnit] follows
 * the device region (mph in the US, UK, ...).
 */
class SettingsStore internal constructor(
    private val store: DataStore<Preferences>,
    private val defaultUnit: () -> SpeedUnit,
) {
    /** Opens the DataStore file at [path]. */
    constructor(path: String, defaultUnit: () -> SpeedUnit) : this(settingsDataStore(path), defaultUnit)

    val settings: Flow<StoredSettings> = store.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { SettingsCodec.read(it, defaultUnit()) }

    suspend fun load(): StoredSettings = settings.first()

    suspend fun saveSpeed(settings: SpeedSettings) {
        store.edit { SettingsCodec.writeSpeed(it, settings) }
    }

    suspend fun saveApp(settings: AppSettings) {
        store.edit { SettingsCodec.writeApp(it, settings) }
    }

    suspend fun saveOdometer(meters: Double) {
        store.edit { SettingsCodec.writeOdometer(it, meters) }
    }
}
