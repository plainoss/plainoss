package app.plainoss.suntracker.ui.charts

import app.plainoss.suntracker.core.PhaseTimeline
import app.plainoss.suntracker.core.SolarCalculator
import app.plainoss.suntracker.core.SunCalendar
import app.plainoss.suntracker.core.SunEvents
import app.plainoss.suntracker.core.SunPhase
import app.plainoss.suntracker.state.Place
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** A phase stretch on the local clock of the day. */
internal data class MinuteSpan(val phase: SunPhase, val start: Float, val end: Float)

/**
 * Everything the charts draw for one place and date. Building it costs a few milliseconds,
 * so the screen remembers it per place and date and scrubbing within the day reuses it.
 */
internal class DayModel(val place: Place, val date: LocalDate) {
    private val latitude = place.point.latitude
    private val longitude = place.point.longitude

    val clock = DayClock(date, place.zoneId)
    val day = SunEvents.forDay(clock.startMillis, clock.endMillis, latitude, longitude)
    private val previousDay = SunCalendar.sunDay(date.minus(DatePeriod(days = 1)), latitude, longitude, place.zoneId)

    /** Day length compared with yesterday. */
    val dayLengthChangeMillis: Long = day.dayLengthMillis - previousDay.dayLengthMillis

    val spans: List<MinuteSpan> = PhaseTimeline.spans(day, latitude, longitude)
        .map { MinuteSpan(it.phase, clock.minuteOf(it.startMillis), clock.minuteOf(it.endMillis)) }

    val rows: List<EventRow> = EventRows.build(day) { SolarCalculator.position(it, latitude, longitude).azimuth }
}
