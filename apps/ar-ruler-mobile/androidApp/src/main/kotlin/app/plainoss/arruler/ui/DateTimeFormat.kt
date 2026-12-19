package app.plainoss.arruler.ui

import java.text.DateFormat
import java.util.Date
import java.util.Locale

private val cachedDateFormat = object : ThreadLocal<Pair<Locale, DateFormat>>() {
    override fun initialValue(): Pair<Locale, DateFormat> {
        val locale = Locale.getDefault()
        return locale to DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale)
    }
}

internal fun formatDateTime(epochMillis: Long): String {
    val currentLocale = Locale.getDefault()
    val entry = cachedDateFormat.get()
    val formatter =
        if (entry != null && entry.first == currentLocale) {
            entry.second
        } else {
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, currentLocale).also {
                cachedDateFormat.set(currentLocale to it)
            }
        }
    return formatter.format(Date(epochMillis))
}
