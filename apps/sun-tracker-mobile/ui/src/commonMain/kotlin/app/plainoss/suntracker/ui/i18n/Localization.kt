package app.plainoss.suntracker.ui.i18n

import androidx.compose.runtime.Composable
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.FormatLabels
import app.plainoss.suntracker.resources.*
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

/**
 * Puts the app language's words into the shared [Format] helpers. Called at the top of the app
 * so everything composed after it in the same frame already formats in the right language.
 */
@Composable
fun ApplyFormatLabels() {
    val compass = stringArrayResource(Res.array.format_compass_points)
    val hours = stringResource(Res.string.format_hours)
    val minutes = stringResource(Res.string.format_minutes)
    val seconds = stringResource(Res.string.format_seconds)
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

/**
 * [date] in the device language and conventions, using the best local pattern for the CLDR
 * [skeleton] (for example "EEEdMMM" gives "Sat, 28 Nov" in English and "Sa., 28. Nov." in German).
 */
internal expect fun formatDate(date: LocalDate, skeleton: String): String

/** One-letter (or shortest) month name for chart axes, e.g. "J" for January; [month] is 1..12. */
expect fun monthInitial(month: Int): String
