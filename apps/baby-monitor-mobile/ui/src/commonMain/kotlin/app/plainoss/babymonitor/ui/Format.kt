package app.plainoss.babymonitor.ui

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** "2 h 14 min", "45 min", "12 s". Units are short and widely understood. */
fun formatDuration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "$s s"
        s < 3600 -> "${s / 60} min"
        else -> {
            val h = s / 3600
            val m = (s % 3600) / 60
            if (m == 0L) "$h h" else "$h h $m min"
        }
    }
}

/** "0:12", "3:05", "1:02:09". */
fun formatClock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "$h:${m.pad()}:${sec.pad()}" else "$m:${sec.pad()}"
}

private fun Long.pad() = toString().padStart(2, '0')

/** Local time of day, "02:47". */
fun formatTimeOfDay(epochMs: Long): String {
    val t = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"
}

fun localHour(epochMs: Long): Int = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(TimeZone.currentSystemDefault()).hour

/** Night colours from 8 pm to 7 am. */
fun isNightHour(epochMs: Long): Boolean = localHour(epochMs).let { it >= 20 || it < 7 }

/** When the automatic night colours next switch (at 7 am or 8 pm): how long the moon button's choice lasts. */
fun nextNightSwitch(epochMs: Long): Long {
    val start = isNightHour(epochMs)
    var t = epochMs
    repeat(24 * 4) {
        t += 15 * 60_000L
        if (isNightHour(t) != start) return t
    }
    return epochMs + 12 * 60 * 60_000L
}

/** The short weekday of a moment in the phone's language ("Tue", "Di."). */
expect fun formatWeekday(epochMs: Long): String

/** When something happened, as short as it can be said: "22:14" today, "Tue 22:14" this week, else just "Tue". */
fun formatSince(epochMs: Long, now: Long): String {
    val zone = TimeZone.currentSystemDefault()
    val day = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(zone).date
    val today = Instant.fromEpochMilliseconds(now).toLocalDateTime(zone).date
    return when {
        day == today -> formatTimeOfDay(epochMs)
        now - epochMs < 6L * 24 * 3_600_000 -> formatWeekday(epochMs) + " " + formatTimeOfDay(epochMs)
        else -> formatWeekday(epochMs)
    }
}
