package app.plainoss.suntracker.data

/** Base map the user picked on the Map tab; remembered between launches. */
enum class MapStyle(val label: String) {
    Streets("Streets"),
    Light("Light"),
    Dark("Dark"),
    Satellite("Satellite"),
    ;

    companion object {
        val Default = Streets

        fun fromName(name: String?): MapStyle? = entries.firstOrNull { it.name == name }
    }
}
