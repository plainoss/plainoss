package app.plainoss.tuner.state

import app.plainoss.tuner.music.NoteNaming
import app.plainoss.tuner.music.Pitches

/** How the tuner decides which note to compare against. */
enum class DetectMode { Auto, Pick, Chromatic }

/** The main pitch display. */
enum class DisplayStyle { Dial, Strobe, Field, Trace }

enum class ToneKind { Pluck, Sine }

enum class ThemeChoice { System, Light, Dark, Black }

data class TunerSettings(
    val a4: Int = Pitches.DEFAULT_A4.toInt(),
    val tuningId: String = "std",
    val mode: DetectMode = DetectMode.Auto,
    val style: DisplayStyle = DisplayStyle.Dial,
    val toleranceCents: Int = 3,
    val autoAdvance: Boolean = true,
    val haptics: Boolean = true,
    val lockSound: Boolean = false,
    val keepScreenOn: Boolean = true,
    val tone: ToneKind = ToneKind.Pluck,
    val theme: ThemeChoice = ThemeChoice.System,
    val naming: NoteNaming = NoteNaming.English,
    val leftHanded: Boolean = false,
    val onboarded: Boolean = false,
    /** Most recently used tunings before the current one, newest first, for one-tap switching. */
    val recentTunings: List<String> = emptyList(),
) {
    companion object {
        val TOLERANCES = listOf(1, 3, 5)
        const val RECENT_COUNT = 3
    }
}

/**
 * Flat string map for key-value storage (Android DataStore, iOS UserDefaults). Unknown or
 * malformed values fall back to defaults so an old or corrupted store never crashes the app.
 */
object SettingsCodec {
    fun encode(s: TunerSettings): Map<String, String> = mapOf(
        "a4" to s.a4.toString(),
        "tuning" to s.tuningId,
        "mode" to s.mode.name,
        "style" to s.style.name,
        "tolerance" to s.toleranceCents.toString(),
        "autoAdvance" to s.autoAdvance.toString(),
        "haptics" to s.haptics.toString(),
        "lockSound" to s.lockSound.toString(),
        "keepScreenOn" to s.keepScreenOn.toString(),
        "tone" to s.tone.name,
        "theme" to s.theme.name,
        "naming" to s.naming.name,
        "leftHanded" to s.leftHanded.toString(),
        "onboarded" to s.onboarded.toString(),
        "recent" to s.recentTunings.joinToString(","),
    )

    fun decode(map: Map<String, String>): TunerSettings {
        val d = TunerSettings()
        fun bool(key: String, default: Boolean) = map[key]?.toBooleanStrictOrNull() ?: default
        return TunerSettings(
            a4 = map["a4"]?.toIntOrNull()?.takeIf { it in Pitches.MIN_A4..Pitches.MAX_A4 } ?: d.a4,
            tuningId = map["tuning"]?.takeIf { it.isNotBlank() } ?: d.tuningId,
            mode = enumOr(map["mode"], d.mode),
            style = enumOr(map["style"], d.style),
            toleranceCents = map["tolerance"]?.toIntOrNull()?.takeIf { it in TunerSettings.TOLERANCES } ?: d.toleranceCents,
            autoAdvance = bool("autoAdvance", d.autoAdvance),
            haptics = bool("haptics", d.haptics),
            lockSound = bool("lockSound", d.lockSound),
            keepScreenOn = bool("keepScreenOn", d.keepScreenOn),
            tone = enumOr(map["tone"], d.tone),
            theme = enumOr(map["theme"], d.theme),
            naming = enumOr(map["naming"], d.naming),
            leftHanded = bool("leftHanded", d.leftHanded),
            onboarded = bool("onboarded", d.onboarded),
            recentTunings = map["recent"].orEmpty().split(',').filter { it.isNotBlank() }.take(TunerSettings.RECENT_COUNT),
        )
    }

    private inline fun <reified E : Enum<E>> enumOr(value: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == value } ?: default
}
