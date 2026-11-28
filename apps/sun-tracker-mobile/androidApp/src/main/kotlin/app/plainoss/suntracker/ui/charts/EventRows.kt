package app.plainoss.suntracker.ui.charts

import android.content.res.Resources
import app.plainoss.suntracker.R
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.SunDay
import app.plainoss.suntracker.core.SunEvent
import app.plainoss.suntracker.core.SunPhase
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
    val timeMillis: Long?,
    val detail: EventDetail,
)

/** What the second line of an [EventRow] says; [text] turns it into words. */
internal sealed interface EventDetail {
    /** The event does not happen today at this latitude. */
    data object Missing : EventDetail

    /** Solar noon: the highest [altitude] and where the sun stands then. */
    data class Noon(val altitude: Double, val azimuth: Double) : EventDetail

    /** Sunrise or sunset, at [azimuth], or null when it does not happen today. */
    data class Horizon(val azimuth: Double?) : EventDetail

    /** The sun's [altitude] at the event, and the [phase] it opens lasting [phaseMillis], if any. */
    data class Altitude(val altitude: Double, val phase: SunPhase? = null, val phaseMillis: Long = 0) : EventDetail
}

internal object EventRows {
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

/** The row's name, e.g. "Sunset" or "Solar noon". */
internal fun EventRow.name(resources: Resources): String =
    event?.let { Names.event(resources, it) } ?: resources.getString(R.string.event_solar_noon)

/** The second line of a row, e.g. "Sun at −6° · blue hour 23 min". */
internal fun EventDetail.text(resources: Resources): String = when (this) {
    EventDetail.Missing -> resources.getString(R.string.chart_event_missing)
    is EventDetail.Noon -> resources.getString(R.string.chart_event_detail_noon, signedDegrees(altitude, 1), Format.compass(azimuth))
    is EventDetail.Horizon -> azimuth?.let { resources.getString(R.string.chart_event_detail_horizon, Format.compass(it)) }
        ?: resources.getString(R.string.chart_event_detail_horizon_unknown)
    is EventDetail.Altitude -> {
        val degrees = signedDegrees(altitude, 0)
        when (phase) {
            SunPhase.BlueHour -> resources.getString(R.string.chart_event_detail_blue_hour, degrees, Format.duration(phaseMillis))
            SunPhase.GoldenHour -> resources.getString(R.string.chart_event_detail_golden_hour, degrees, Format.duration(phaseMillis))
            else -> resources.getString(R.string.chart_event_detail_altitude, degrees)
        }
    }
}

/** "in 1 h 12 min" until an event [deltaMillis] ahead. */
internal fun relativeLabel(resources: Resources, deltaMillis: Long): String =
    if (deltaMillis < 60_000L) {
        resources.getString(R.string.chart_relative_soon)
    } else {
        resources.getString(R.string.chart_relative_in, Format.duration(deltaMillis))
    }

/** Degrees with a typographic minus, e.g. "−12°" or "19.6°". */
internal fun signedDegrees(value: Double, decimals: Int): String {
    val text = Format.degrees(abs(value), decimals)
    val isZero = text.trimEnd('°').all { it == '0' || it == '.' }
    return if (value < 0 && !isZero) "−$text" else text
}
