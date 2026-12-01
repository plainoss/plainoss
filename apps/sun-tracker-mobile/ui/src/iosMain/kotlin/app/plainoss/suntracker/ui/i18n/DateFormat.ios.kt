package app.plainoss.suntracker.ui.i18n

import kotlinx.datetime.LocalDate
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierGregorian
import platform.Foundation.NSDateComponents
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.currentLocale
import platform.Foundation.timeZoneForSecondsFromGMT

private val utc = NSTimeZone.timeZoneForSecondsFromGMT(0)

private fun gregorian(): NSCalendar = NSCalendar(calendarIdentifier = NSCalendarIdentifierGregorian).apply { timeZone = utc }

internal actual fun formatDate(date: LocalDate, skeleton: String): String {
    val calendar = gregorian()
    val components = NSDateComponents().apply {
        year = date.year.toLong()
        month = date.month.ordinal.toLong() + 1
        day = date.day.toLong()
    }
    val instant = calendar.dateFromComponents(components) ?: return date.toString()
    val formatter = NSDateFormatter().apply {
        locale = NSLocale.currentLocale
        timeZone = utc
        this.calendar = calendar
        setLocalizedDateFormatFromTemplate(skeleton)
    }
    return formatter.stringFromDate(instant)
}

actual fun monthInitial(month: Int): String {
    val formatter = NSDateFormatter().apply { locale = NSLocale.currentLocale }
    return formatter.veryShortStandaloneMonthSymbols[month - 1] as String
}
