package app.plainoss.babymonitor.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val weekdayFormatter = ThreadLocal<Pair<Locale, SimpleDateFormat>>()

fun formatWeekday(epochMs: Long): String {
    val locale = Locale.getDefault()
    val cached = weekdayFormatter.get()
    val fmt = if (cached != null && cached.first == locale) {
        cached.second
    } else {
        SimpleDateFormat("EEE", locale).also { weekdayFormatter.set(locale to it) }
    }
    return fmt.format(Date(epochMs))
}
