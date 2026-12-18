package app.plainoss.arruler.ui

import java.text.DateFormat
import java.util.Date

internal fun formatDateTime(epochMillis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMillis))
