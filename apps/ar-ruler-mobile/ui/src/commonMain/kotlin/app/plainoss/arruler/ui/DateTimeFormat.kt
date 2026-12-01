package app.plainoss.arruler.ui

/** Date and time of [epochMillis] in the device's short local format, such as "12/1/26, 2:30 PM". */
internal expect fun formatDateTime(epochMillis: Long): String
