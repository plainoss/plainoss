package app.plainoss.babymonitor.session

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.dateWithTimeIntervalSince1970

actual fun formatWeekday(epochMs: Long): String {
    val formatter = NSDateFormatter()
    formatter.setLocalizedDateFormatFromTemplate("EEE")
    return formatter.stringFromDate(NSDate.dateWithTimeIntervalSince1970(epochMs / 1000.0))
}
