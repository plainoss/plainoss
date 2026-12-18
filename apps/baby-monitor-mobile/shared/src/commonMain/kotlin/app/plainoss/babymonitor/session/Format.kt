package app.plainoss.babymonitor.session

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

/** Short localized month and day ("Dec 10", "10 Dec") without trailing abbreviation dots. */
expect fun formatShortDate(epochMs: Long): String

/** True when [epochMs] falls on the same local calendar day as [now]. */
fun isSameDay(epochMs: Long, now: Long): Boolean {
    val zone = TimeZone.currentSystemDefault()
    val day = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(zone).date
    val today = Instant.fromEpochMilliseconds(now).toLocalDateTime(zone).date
    return day == today
}

/**
 * When something happened, as short as it can be said without losing the time:
 * "22:14" today, "Tue 22:14" this week, else "Dec 10, 22:14".
 */
fun formatSince(epochMs: Long, now: Long): String {
    val time = formatTimeOfDay(epochMs)
    return when {
        isSameDay(epochMs, now) -> time
        now - epochMs in 0L until 6L * 24 * 3_600_000 -> "${formatWeekday(epochMs)} $time"
        else -> "${formatShortDate(epochMs)}, $time"
    }
}

/** A device name worth showing, or null for technical ones like "sdk_gphone64_arm64" or a bare "iPhone". */
fun friendlyName(name: String): String? {
    val n = name.trim()
    if (n.isEmpty() || n.contains('_') || n.startsWith("sdk", ignoreCase = true)) return null
    if (n.equals("iPhone", true) || n.equals("iPad", true) || n.equals("Parent phone", true)) return null
    return n
}

/** [names] in the same order, a name that repeats numbered from its second time on: "Baby phone", "Baby phone (2)". */
fun numberRepeats(names: List<String>): List<String> {
    val seen = mutableMapOf<String, Int>()
    return names.map { name ->
        val n = (seen[name] ?: 0) + 1
        seen[name] = n
        if (n == 1) name else "$name ($n)"
    }
}

/** The check number as shown on both phones: "47 21". */
fun checkNumberText(check: String): String = check.chunked(2).joinToString(" ")
