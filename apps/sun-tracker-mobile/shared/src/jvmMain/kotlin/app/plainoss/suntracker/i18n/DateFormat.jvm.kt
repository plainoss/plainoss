package app.plainoss.suntracker.i18n

import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate

private val skeletonPatterns = mapOf(
    "EEEdMMM" to "EEE, d MMM",
    "EEEdMMMy" to "EEE, d MMM y",
    "EEEEdMMMMy" to "EEEE, d MMMM y",
    "dMMM" to "d MMM",
    "EEEd" to "EEE d",
)

actual fun formatDate(date: LocalDate, skeleton: String): String {
    val pattern = skeletonPatterns[skeleton] ?: skeleton
    val locale = Locale.getDefault()
    return date.toJavaLocalDate().format(DateTimeFormatter.ofPattern(pattern, locale))
}

actual fun monthInitial(month: Int): String =
    Month.of(month).getDisplayName(TextStyle.NARROW_STANDALONE, Locale.getDefault())
