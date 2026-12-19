package app.plainoss.suntracker.ui.i18n

import android.text.format.DateFormat
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate

internal actual fun formatDate(date: LocalDate, skeleton: String): String {
    val locale = Locale.getDefault()
    return date.toJavaLocalDate().format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale))
}

actual fun monthInitial(month: Int): String = Month.of(month).getDisplayName(TextStyle.NARROW_STANDALONE, Locale.getDefault())
