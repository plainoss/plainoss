package app.plainoss.arruler.ui

import java.text.DateFormat
import java.util.Date

internal actual fun formatDateTime(epochMillis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(epochMillis))
