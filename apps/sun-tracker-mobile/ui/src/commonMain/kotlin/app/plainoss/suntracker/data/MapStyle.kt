package app.plainoss.suntracker.data

import app.plainoss.suntracker.resources.*
import org.jetbrains.compose.resources.StringResource

/** Base map the user picked on the Map tab; remembered between launches by [name]. */
enum class MapStyle(val labelRes: StringResource) {
    Streets(Res.string.map_style_streets),
    Dark(Res.string.map_style_dark),
    Satellite(Res.string.map_style_satellite),
    ;

    companion object {
        val Default = Streets

        fun fromName(name: String?): MapStyle? = entries.firstOrNull { it.name == name }
    }
}
