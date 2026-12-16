package app.plainoss.suntracker.ui.charts

import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.SunDay
import app.plainoss.suntracker.core.SunEvent
import app.plainoss.suntracker.core.SunPhase
import kotlin.math.abs

/**
 * One line of the event list.
 *
 * @property event the sun event, or null for the solar noon row.
 * @property timeMillis when it happens, or null when it does not happen on this day.
 */
data class EventRow(
    val key: String,
    val event: SunEvent?,
    val timeMillis: Long?,
    val detail: EventDetail,
)

/** What the second line of an [EventRow] says; UI layers turn it into localized text. */
sealed interface EventDetail {
    /** The event does not happen today at this latitude. */
    data object Missing : EventDetail

    /** Solar noon: the highest [altitude] and where the sun stands then. */
    data class Noon(val altitude: Double, val azimuth: Double) : EventDetail

    /** Sunrise or sunset, at [azimuth], or null when it does not happen today. */
    data class Horizon(val azimuth: Double?) : EventDetail

    /** The sun's [altitude] at the event, and the [phase] it opens lasting [phaseMillis], if any. */
    data class Altitude(val altitude: Double, val phase: SunPhase? = null, val phaseMillis: Long = 0) : EventDetail
}

object EventRows {
    const val NOON_KEY = "SolarNoon"

    /** Rows whose detail also names the light phase they open, paired with the event that closes it. */
    private val phaseStarts = mapOf(
        SunEvent.CivilDawn to (SunEvent.BlueHourMorningEnd to SunPhase.BlueHour),
        SunEvent.BlueHourMorningEnd to (SunEvent.GoldenHourMorningEnd to SunPhase.GoldenHour),
        SunEvent.GoldenHourEveningStart to (SunEvent.BlueHourEveningStart to SunPhase.GoldenHour),
        SunEvent.BlueHourEveningStart to (SunEvent.CivilDusk to SunPhase.BlueHour),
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
                EventDetail.Missing
            } else {
                detail(event, day, time, azimuthAt)
            }
            return EventRow(event.name, event, time, detail)
        }
        val noon = EventRow(
            key = NOON_KEY,
            event = null,
            timeMillis = day.solarNoonMillis,
            detail = EventDetail.Noon(day.noonAltitude, azimuthAt(day.solarNoonMillis)),
        )
        return morning.map(::row) + noon + evening.map(::row)
    }

    /** Index of the first row after [epochMillis], or −1 when nothing else happens today. */
    fun nextIndex(rows: List<EventRow>, epochMillis: Long): Int {
        val next = rows.withIndex().filter { (_, r) -> r.timeMillis != null && r.timeMillis > epochMillis }.minByOrNull { it.value.timeMillis!! }
        return next?.index ?: -1
    }

    private fun detail(event: SunEvent, day: SunDay, time: Long?, azimuthAt: (Long) -> Double): EventDetail {
        if (event == SunEvent.Sunrise || event == SunEvent.Sunset) return EventDetail.Horizon(time?.let(azimuthAt))
        val where = EventDetail.Altitude(event.altitude)
        val (end, phase) = phaseStarts[event] ?: return where
        val endTime = day[end]
        if (time == null || endTime == null || endTime <= time) return where
        return where.copy(phase = phase, phaseMillis = endTime - time)
    }
}

/** Degrees with a typographic minus, e.g. "−12°" or "19.6°". */
fun signedDegrees(value: Double, decimals: Int): String {
    val text = Format.degrees(abs(value), decimals)
    val isZero = text.trimEnd('°').all { it == '0' || it == '.' }
    return if (value < 0 && !isZero) "−$text" else text
}
