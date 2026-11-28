package app.plainoss.suntracker.ui.charts

import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.SunDay
import app.plainoss.suntracker.core.SunEvent
import app.plainoss.suntracker.ui.theme.Names
import kotlin.math.abs

/**
 * One line of the event list.
 *
 * @property event the sun event, or null for the solar noon row.
 * @property timeMillis when it happens, or null when it does not happen on this day.
 */
internal data class EventRow(
    val key: String,
    val event: SunEvent?,
    val name: String,
    val timeMillis: Long?,
    val detail: String,
)

internal object EventRows {
    const val NOON_KEY = "SolarNoon"
    const val MISSING_TEXT = "Doesn't happen today at this latitude"

    /** Rows whose detail also names the light phase they open, paired with the event that closes it. */
    private val phaseStarts = mapOf(
        SunEvent.CivilDawn to (SunEvent.BlueHourMorningEnd to "blue hour"),
        SunEvent.BlueHourMorningEnd to (SunEvent.GoldenHourMorningEnd to "golden hour"),
        SunEvent.GoldenHourEveningStart to (SunEvent.BlueHourEveningStart to "golden hour"),
        SunEvent.BlueHourEveningStart to (SunEvent.CivilDusk to "blue hour"),
    )

    /**
     * Every [SunEvent] in day order with solar noon between the morning and evening golden hour.
     * Only the first missing event explains why it is missing, so the list does not repeat itself.
     *
     * @param azimuthAt sun azimuth at an instant, used to say where the sun rises, sets and culminates.
     */
    fun build(day: SunDay, azimuthAt: (Long) -> Double): List<EventRow> {
        val morning = SunEvent.entries.filter { it.rising }
        val evening = SunEvent.entries.filterNot { it.rising }
        var explained = false
        fun row(event: SunEvent): EventRow {
            val time = day[event]
            val detail = if (time == null && !explained) {
                explained = true
                MISSING_TEXT
            } else {
                detail(event, day, time, azimuthAt)
            }
            return EventRow(event.name, event, Names.event(event), time, detail)
        }
        val noon = EventRow(
            key = NOON_KEY,
            event = null,
            name = "Solar noon",
            timeMillis = day.solarNoonMillis,
            detail = "Highest at ${signedDegrees(day.noonAltitude, 1)}, ${Format.compass(azimuthAt(day.solarNoonMillis))}",
        )
        return morning.map(::row) + noon + evening.map(::row)
    }

    /** Index of the first row after [epochMillis], or −1 when nothing else happens today. */
    fun nextIndex(rows: List<EventRow>, epochMillis: Long): Int {
        val next = rows.withIndex().filter { (_, r) -> r.timeMillis != null && r.timeMillis > epochMillis }.minByOrNull { it.value.timeMillis!! }
        return next?.index ?: -1
    }

    private fun detail(event: SunEvent, day: SunDay, time: Long?, azimuthAt: (Long) -> Double): String {
        val where = when (event) {
            SunEvent.Sunrise, SunEvent.Sunset ->
                if (time == null) "Sun on the horizon" else "On the horizon, ${Format.compass(azimuthAt(time))}"
            else -> "Sun at ${signedDegrees(event.altitude, 0)}"
        }
        val (end, phaseName) = phaseStarts[event] ?: return where
        val endTime = day[end]
        if (time == null || endTime == null || endTime <= time) return where
        return "$where · $phaseName ${Format.duration(endTime - time)}"
    }
}

/** "in 1 h 12 min" until an event [deltaMillis] ahead. */
internal fun relativeLabel(deltaMillis: Long): String =
    if (deltaMillis < 60_000L) "in less than a minute" else "in ${Format.duration(deltaMillis)}"

/** Degrees with a typographic minus, e.g. "−12°" or "19.6°". */
internal fun signedDegrees(value: Double, decimals: Int): String {
    val text = Format.degrees(abs(value), decimals)
    val isZero = text.trimEnd('°').all { it == '0' || it == '.' }
    return if (value < 0 && !isZero) "−$text" else text
}
