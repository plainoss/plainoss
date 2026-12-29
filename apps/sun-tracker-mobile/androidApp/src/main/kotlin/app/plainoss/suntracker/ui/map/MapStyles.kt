package app.plainoss.suntracker.ui.map

import app.plainoss.suntracker.data.MapStyle

/** The base maps the Map tab offers. */
object MapStyles {
    val available: List<MapStyle> = MapStyle.entries

    /** The style to show for a saved choice; unknown or retired choices fall back to the default. */
    fun resolve(style: MapStyle?): MapStyle = style?.takeIf { it in available } ?: MapStyle.Default
}
