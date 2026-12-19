package app.plainoss.suntracker.ui.i18n

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import app.plainoss.suntracker.R
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.FormatLabels
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate

/**
 * Puts the app language's words into the shared [Format] helpers. Called at the top of the app
 * so everything composed after it in the same frame already formats in the right language.
 */
@Composable
fun ApplyFormatLabels() {
    val compass = stringArrayResource(R.array.format_compass_points).toList()
    val hours = stringResource(R.string.format_hours)
    val minutes = stringResource(R.string.format_minutes)
    val seconds = stringResource(R.string.format_seconds)
    // Incomplete translations would break formatting; keep the previous labels instead.
    if (compass.size != 16 || listOf(hours, minutes, seconds).any { "%1\$d" !in it }) return
    val labels = FormatLabels(compass16 = compass, hours = hours, minutes = minutes, seconds = seconds)
    if (Format.labels != labels) Format.labels = labels
}

/** Weekday, day and short month in the device language, e.g. "Sat, 28 Nov". */
fun LocalDate.shortLabel(): String = formatDate(this, "EEEdMMM")

/** Like [shortLabel] with the year, e.g. "Sat, 28 Nov 2026". */
fun LocalDate.shortLabelWithYear(): String = formatDate(this, "EEEdMMMy")

/** Full weekday, day, month and year, e.g. "Saturday, 28 November 2026". */
fun LocalDate.longLabel(): String = formatDate(this, "EEEEdMMMMy")

/** Day and short month, e.g. "21 Jun". */
fun LocalDate.dayMonthLabel(): String = formatDate(this, "dMMM")

/** Short weekday and day, e.g. "Sat 28", for midnight ticks. */
fun LocalDate.weekdayDayLabel(): String = formatDate(this, "EEEd")

private val dateFormatters = ConcurrentHashMap<Pair<Locale, String>, DateTimeFormatter>()

internal fun formatDate(date: LocalDate, skeleton: String): String {
    val locale = Locale.getDefault()
    val formatter = dateFormatters.getOrPut(locale to skeleton) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
    }
    return date.toJavaLocalDate().format(formatter)
}

/** One-letter (or shortest) month name for chart axes, e.g. "J" for January; [month] is 1..12. */
fun monthInitial(month: Int): String = Month.of(month).getDisplayName(TextStyle.NARROW_STANDALONE, Locale.getDefault())
