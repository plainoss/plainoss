package app.plainoss.babymonitor.session

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

actual fun formatWeekday(epochMs: Long): String = SimpleDateFormat("EEE", Locale.getDefault()).format(Date(epochMs))

actual fun formatShortDate(epochMs: Long): String = SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(epochMs))
