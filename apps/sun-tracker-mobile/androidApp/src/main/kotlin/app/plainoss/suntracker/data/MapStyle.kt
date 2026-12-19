package app.plainoss.suntracker.data

import app.plainoss.suntracker.R

import androidx.annotation.StringRes

/** Base map the user picked on the Map tab; remembered between launches by [name]. */
enum class MapStyle(@StringRes val labelRes: Int) {
    Streets(R.string.map_style_streets),
    Dark(R.string.map_style_dark),
    Satellite(R.string.map_style_satellite),
    ;

    companion object {
        val Default = Streets

        fun fromName(name: String?): MapStyle? = entries.firstOrNull { it.name == name }
    }
}
