package app.plainoss.speedometer.gauge

import app.plainoss.speedometer.core.SpeedUnit

/** One tick mark; [labelled] ticks are a subset of [major] ones. */
data class GaugeTick(val value: Int, val major: Boolean, val labelled: Boolean) {
    /** Locale-free label text; the app may format [value] with local digits instead. */
    val label: String? get() = if (labelled) value.toString() else null
}

/**
 * Range and tick layout for the dial and tape, 0 to [fullScale] in [unit]. Full scales
 * come from a short per-unit ladder and are picked from the recent max speed (and the
 * alert limit), so a car at rest reads 0–60 km/h instead of 0–260.
 */
data class GaugeScale(
    val unit: SpeedUnit,
    val fullScale: Int,
    val minorStep: Int,
    val majorStep: Int,
    val labelStep: Int,
) {
    init {
        require(fullScale > 0 && minorStep > 0 && majorStep % minorStep == 0 && labelStep % majorStep == 0) {
            "Inconsistent gauge scale"
        }
    }

    val ticks: List<GaugeTick>
        get() = (0..fullScale step minorStep).map { v ->
            GaugeTick(v, major = v % majorStep == 0, labelled = v % labelStep == 0)
        }

    /** Where [mps] sits on the scale, 0–1, clamped. */
    fun fraction(mps: Double): Double = (unit.fromMps(mps) / fullScale).coerceIn(0.0, 1.0)

    companion object {
        /** Speed must stay below this share of full scale, leaving room for the needle. */
        const val HEADROOM = 1.1

        private data class Step(val full: Int, val minor: Int, val major: Int, val label: Int)

        private fun ladder(unit: SpeedUnit): List<Step> = when (unit) {
            SpeedUnit.KMH -> listOf(Step(60, 2, 10, 10), Step(120, 5, 10, 20), Step(200, 5, 10, 20), Step(300, 10, 50, 50))
            SpeedUnit.MPH -> listOf(Step(40, 1, 5, 10), Step(80, 2, 10, 10), Step(120, 5, 10, 20), Step(200, 5, 20, 40))
            SpeedUnit.KNOTS -> listOf(Step(30, 1, 5, 5), Step(60, 2, 10, 10), Step(100, 5, 10, 20), Step(160, 5, 20, 40))
        }

        /** The full-scale values available for [unit], ascending. */
        fun fullScales(unit: SpeedUnit): List<Int> = ladder(unit).map { it.full }

        /** The scale with exactly [fullScale] (must be on the ladder). */
        fun of(unit: SpeedUnit, fullScale: Int): GaugeScale {
            val s = ladder(unit).firstOrNull { it.full == fullScale } ?: error("No $fullScale ${unit.symbol} scale")
            return GaugeScale(unit, s.full, s.minor, s.major, s.label)
        }

        /**
         * Smallest ladder scale that fits [recentMaxMps] and [limitMps] with 10 % headroom;
         * the largest when nothing fits. Feed it a recent max (e.g. the trip max or the
         * sparkline peak), not the instant speed, so the dial does not rescale constantly.
         */
        fun forSpeeds(unit: SpeedUnit, recentMaxMps: Double, limitMps: Double? = null): GaugeScale {
            val need = unit.fromMps(maxOf(recentMaxMps, limitMps ?: 0.0, 0.0)) * HEADROOM
            val s = ladder(unit).firstOrNull { it.full >= need } ?: ladder(unit).last()
            return GaugeScale(unit, s.full, s.minor, s.major, s.label)
        }
    }
}
