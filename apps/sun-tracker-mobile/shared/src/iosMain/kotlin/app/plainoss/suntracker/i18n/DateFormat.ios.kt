package app.plainoss.suntracker.i18n

import kotlinx.datetime.LocalDate
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierGregorian
import platform.Foundation.NSDateComponents
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSLock
import platform.Foundation.NSTimeZone
import platform.Foundation.currentLocale
import platform.Foundation.languageCode
import platform.Foundation.localeIdentifier
import platform.Foundation.timeZoneForSecondsFromGMT

private val utc = NSTimeZone.timeZoneForSecondsFromGMT(0)
private val gregorianCalendar = NSCalendar(calendarIdentifier = NSCalendarIdentifierGregorian).apply { timeZone = utc }
private val formatterLock = NSLock()
private val skeletonFormatters = mutableMapOf<Pair<String, String>, NSDateFormatter>()
private val monthInitialsCache = mutableMapOf<String, List<String>>()
private val englishDayDotRegex = Regex("""\bd\.""")

internal fun sanitizedPatternFor(locale: NSLocale, skeleton: String): String? {
    val pattern = NSDateFormatter.dateFormatFromTemplate(skeleton, options = 0uL, locale = locale) ?: return null
    return if (locale.languageCode == "en") {
        pattern.replace(englishDayDotRegex, "d")
    } else {
        pattern
    }
}

private fun formatterFor(locale: NSLocale, skeleton: String): NSDateFormatter {
    val key = locale.localeIdentifier to skeleton
    return skeletonFormatters.getOrPut(key) {
        NSDateFormatter().apply {
            this.locale = locale
            timeZone = utc
            calendar = gregorianCalendar
            val pattern = sanitizedPatternFor(locale, skeleton)
            if (pattern != null) {
                dateFormat = pattern
            } else {
                setLocalizedDateFormatFromTemplate(skeleton)
            }
        }
    }
}

internal fun formatDate(date: LocalDate, skeleton: String, locale: NSLocale): String {
    val components = NSDateComponents().apply {
        year = date.year.toLong()
        month = date.month.ordinal.toLong() + 1
        day = date.day.toLong()
    }
    val instant = gregorianCalendar.dateFromComponents(components) ?: return date.toString()
    formatterLock.lock()
    return try {
        formatterFor(locale, skeleton).stringFromDate(instant)
    } finally {
        formatterLock.unlock()
    }
}

actual fun formatDate(date: LocalDate, skeleton: String): String =
    formatDate(date, skeleton, NSLocale.currentLocale)

actual fun monthInitial(month: Int): String {
    require(month in 1..12) { "Month out of range: $month" }
    val locale = NSLocale.currentLocale
    val key = locale.localeIdentifier
    formatterLock.lock()
    return try {
        val symbols = monthInitialsCache.getOrPut(key) {
            val formatter = NSDateFormatter().apply {
                this.locale = locale
                this.calendar = gregorianCalendar
            }
            @Suppress("UNCHECKED_CAST")
            (formatter.veryShortStandaloneMonthSymbols as List<String>)
        }
        symbols[month - 1]
    } finally {
        formatterLock.unlock()
    }
}
