package app.plainoss.suntracker.i18n

import kotlinx.datetime.LocalDate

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

/** Convenience wrapper for Swift callers formatting [LocalDate] values. */
object DateFormatter {
    fun shortLabel(date: LocalDate): String = date.shortLabel()
    fun shortLabelWithYear(date: LocalDate): String = date.shortLabelWithYear()
    fun longLabel(date: LocalDate): String = date.longLabel()
    fun dayMonthLabel(date: LocalDate): String = date.dayMonthLabel()
    fun weekdayDayLabel(date: LocalDate): String = date.weekdayDayLabel()
    fun monthInitial(month: Int): String = app.plainoss.suntracker.i18n.monthInitial(month)
}

/**
 * [date] in the device language and conventions, using the best local pattern for the CLDR
 * [skeleton] (for example "EEEdMMM" gives "Sat, 28 Nov" in English and "Sa., 28. Nov." in German).
 */
expect fun formatDate(date: LocalDate, skeleton: String): String

/** One-letter (or shortest) month name for chart axes, e.g. "J" for January; [month] is 1..12. */
expect fun monthInitial(month: Int): String
