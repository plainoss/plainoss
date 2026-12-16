package app.plainoss.suntracker.data

/** Base map the user picked on the Map tab; remembered between launches by [name]. */
enum class MapStyle {
    Streets,
    Dark,
    Satellite,
    ;

    companion object {
        val Default = Streets

        fun fromName(name: String?): MapStyle? = entries.firstOrNull { it.name == name }
    }
}
