package app.plainoss.suntracker.ui.i18n

import android.content.res.Resources
import android.text.format.DateFormat
import app.plainoss.suntracker.R
import app.plainoss.suntracker.core.Format
import app.plainoss.suntracker.core.FormatLabels
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate

/** Puts the device language's words into the shared [Format] helpers. */
fun applyFormatLabels(resources: Resources) {
    Format.labels = FormatLabels(
        compass16 = resources.getStringArray(R.array.format_compass_points).toList(),
        hours = resources.getString(R.string.format_hours),
        minutes = resources.getString(R.string.format_minutes),
        seconds = resources.getString(R.string.format_seconds),
    )
}

private fun pattern(skeleton: String, locale: Locale): DateTimeFormatter =
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)

/** Weekday, day and short month in the device language, e.g. "Sat, 28 Nov". */
fun LocalDate.shortLabel(locale: Locale = Locale.getDefault()): String =
    toJavaLocalDate().format(pattern("EEEdMMM", locale))

/** Like [shortLabel] with the year, e.g. "Sat, 28 Nov 2026". */
fun LocalDate.shortLabelWithYear(locale: Locale = Locale.getDefault()): String =
    toJavaLocalDate().format(pattern("EEEdMMMy", locale))

/** Full weekday, day, month and year, e.g. "Saturday, 28 November 2026". */
fun LocalDate.longLabel(locale: Locale = Locale.getDefault()): String =
    toJavaLocalDate().format(pattern("EEEEdMMMMy", locale))

/** One-letter (or shortest) month name for chart axes, e.g. "J" for January. */
fun monthInitial(month: Int, locale: Locale = Locale.getDefault()): String =
    java.time.Month.of(month).getDisplayName(TextStyle.NARROW_STANDALONE, locale)
