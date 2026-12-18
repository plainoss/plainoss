package app.plainoss.speedometer.data

/** Live-screen gauge styles, in swipe order. */
enum class GaugeStyle {
    Numeral,
    Dial,
    Tape,
    Ambient,
    ;

    companion object {
        fun fromName(name: String?): GaugeStyle? = entries.firstOrNull { it.name == name }
    }
}

/** Shape of the Float widget. */
enum class FloatShape {
    Pill,
    Round,
    ;

    companion object {
        fun fromName(name: String?): FloatShape? = entries.firstOrNull { it.name == name }
    }
}

/** Size of the Float widget (S, M, L in the style panel). */
enum class FloatSize {
    Small,
    Medium,
    Large,
    ;

    companion object {
        fun fromName(name: String?): FloatSize? = entries.firstOrNull { it.name == name }
    }
}

/**
 * App choices the speed engine does not need. The engine's own settings (unit, limit, alert
 * toggles, auto trip, auto pause) live in [app.plainoss.speedometer.state.SpeedSettings].
 */
data class AppSettings(
    val gaugeStyle: GaugeStyle = GaugeStyle.Numeral,
    /** Hide everything on the live screen except the number. */
    val speedOnly: Boolean = false,
    /** Pure #000 background; off uses a very dark grey. */
    val trueBlack: Boolean = true,
    /** Keep the display awake while the live screen is visible. */
    val keepScreenOn: Boolean = true,
    /** Full brightness in the HUD. */
    val hudBoost: Boolean = true,
    /** Keep finished trips on this device. */
    val saveHistory: Boolean = true,
    val floatShape: FloatShape = FloatShape.Pill,
    val floatSize: FloatSize = FloatSize.Medium,
    /** Float opacity, [MIN_FLOAT_OPACITY] to 1. */
    val floatOpacity: Float = DEFAULT_FLOAT_OPACITY,
    /**
     * Float position as fractions of the usable screen (0 = left/top edge, 1 = right/bottom),
     * so it survives rotation; null until the user has moved it.
     */
    val floatX: Float? = null,
    val floatY: Float? = null,
    /** The "Display over other apps" explainer was shown once. */
    val floatExplainerSeen: Boolean = false,
    /** The HUD's one-line mirror hint was shown once. */
    val hudHintSeen: Boolean = false,
    /** The location permission was requested at least once (decides intro vs. recovery card). */
    val locationAsked: Boolean = false,
    /** The notification permission (Android 13+) was requested once. */
    val notificationsAsked: Boolean = false,
) {
    companion object {
        const val MIN_FLOAT_OPACITY = 0.6f

        /** Float starts slightly see-through so the map under it stays readable. */
        const val DEFAULT_FLOAT_OPACITY = 0.9f
    }
}
