package app.plainoss.speedometer.ui.trip

import android.content.Context
import android.content.res.Resources
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import app.plainoss.speedometer.R
import app.plainoss.speedometer.core.Units
import app.plainoss.speedometer.trip.TripSummary
import app.plainoss.speedometer.ui.format.SpeedFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Trip dates and short durations in the device language: "Tue, 3 Dec · 14:02",
 * "14:02–14:37" (12- or 24-hour as the user set it), "23 min", "1 h 05 min".
 */
class TripText(context: Context, private val resources: Resources, private val format: SpeedFormat) {
    private val locale: Locale = format.locale
    private val day = SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEdMMM"), locale)
    private val time = DateFormat.getTimeFormat(context)

    fun day(epochMs: Long): String = day.format(Date(epochMs))

    fun time(epochMs: Long): String = time.format(Date(epochMs))

    /** "Tue, 3 Dec · 14:02". */
    fun dayTime(epochMs: Long): String = resources.getString(R.string.trip_date_time, day(epochMs), time(epochMs))

    /** "Tue, 3 Dec · 14:02–14:37". */
    fun span(trip: TripSummary): String = resources.getString(
        R.string.trip_date_time,
        day(trip.startEpochMs),
        resources.getString(R.string.trip_time_range, time(trip.startEpochMs), time(trip.endEpochMs)),
    )

    /** "45 s", "23 min" or "1 h 05 min". */
    fun shortDuration(ms: Long): String {
        val t = Units.hms(ms)
        return when {
            t.hours > 0 -> resources.getString(R.string.duration_hours_minutes, format.int(t.hours.toInt()), twoDigits(t.minutes))
            t.minutes > 0 -> resources.getString(R.string.duration_minutes, format.int(t.minutes))
            else -> resources.getString(R.string.duration_seconds, format.int(t.seconds))
        }
    }

    private fun twoDigits(value: Int): String = String.format(locale, "%02d", value)
}

@Composable
fun rememberTripText(format: SpeedFormat): TripText {
    val context = LocalContext.current
    val resources = LocalResources.current
    return remember(context, resources, format) { TripText(context, resources, format) }
}
