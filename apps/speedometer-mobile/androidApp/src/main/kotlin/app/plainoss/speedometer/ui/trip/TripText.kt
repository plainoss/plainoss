package app.plainoss.speedometer.ui.trip

import app.plainoss.speedometer.R

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import app.plainoss.speedometer.core.Units
import app.plainoss.speedometer.trip.TripSummary
import app.plainoss.speedometer.ui.format.SpeedFormat
import app.plainoss.speedometer.ui.format.fill
import androidx.compose.ui.res.stringResource

/** Dates and clock times in the device language and the user's 12- or 24-hour setting. */
interface DateTexts {
    /** "Tue, 3 Dec". */
    fun day(epochMs: Long): String

    /** "14:02" or "2:02 PM". */
    fun time(epochMs: Long): String
}

/** Patterns for [TripText], in one language. */
@Immutable
data class TripStrings(
    val dateTime: String,
    val timeRange: String,
    val hoursMinutes: String,
    val minutes: String,
    val seconds: String,
)

/**
 * Trip dates and short durations in the device language: "Tue, 3 Dec · 14:02",
 * "14:02–14:37" (12- or 24-hour as the user set it), "23 min", "1 h 05 min".
 */
class TripText(private val dates: DateTexts, private val strings: TripStrings, private val format: SpeedFormat) {
    fun day(epochMs: Long): String = dates.day(epochMs)

    fun time(epochMs: Long): String = dates.time(epochMs)

    /** "Tue, 3 Dec · 14:02". */
    fun dayTime(epochMs: Long): String = fill(strings.dateTime, day(epochMs), time(epochMs))

    /** "Tue, 3 Dec · 14:02–14:37". */
    fun span(trip: TripSummary): String = fill(
        strings.dateTime,
        day(trip.startEpochMs),
        fill(strings.timeRange, time(trip.startEpochMs), time(trip.endEpochMs)),
    )

    /** "45 s", "23 min" or "1 h 05 min". */
    fun shortDuration(ms: Long): String {
        val t = Units.hms(ms)
        return when {
            t.hours > 0 -> fill(strings.hoursMinutes, format.int(t.hours.toInt()), format.padded(t.minutes, 2))
            t.minutes > 0 -> fill(strings.minutes, format.int(t.minutes))
            else -> fill(strings.seconds, format.int(t.seconds))
        }
    }
}

@Composable
fun rememberTripText(format: SpeedFormat): TripText {
    val dates = rememberDateTexts(format.languageTag)
    val strings = TripStrings(
        dateTime = stringResource(R.string.trip_date_time),
        timeRange = stringResource(R.string.trip_time_range),
        hoursMinutes = stringResource(R.string.duration_hours_minutes),
        minutes = stringResource(R.string.duration_minutes),
        seconds = stringResource(R.string.duration_seconds),
    )
    return remember(dates, strings, format) { TripText(dates, strings, format) }
}
