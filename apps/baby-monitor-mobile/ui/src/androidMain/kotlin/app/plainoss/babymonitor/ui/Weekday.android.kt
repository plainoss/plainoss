package app.plainoss.babymonitor.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

actual fun formatWeekday(epochMs: Long): String = SimpleDateFormat("EEE", Locale.getDefault()).format(Date(epochMs))
