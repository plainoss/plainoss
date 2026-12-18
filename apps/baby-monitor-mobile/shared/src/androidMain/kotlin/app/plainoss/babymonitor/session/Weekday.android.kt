package app.plainoss.babymonitor.session

import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

actual fun formatWeekday(epochMs: Long): String = SimpleDateFormat("EEE", Locale.getDefault()).format(Date(epochMs))

actual fun formatShortDate(epochMs: Long): String {
    val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMd")
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(epochMs))
}
