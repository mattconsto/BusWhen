package uk.consto.buswhen.data.api

import uk.consto.buswhen.AppConstants
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException

/** Parses the ISO-8601 timestamps used by the arrival feeds. */
fun parseIsoTime(value: String?): Long? {
    if (value.isNullOrBlank()) return null
    return try {
        Instant.parse(value).toEpochMilli()
    } catch (_: DateTimeParseException) {
        null
    }
}

/** Returns the first parseable timestamp among the candidates, ignoring null/blank strings. */
fun parseFirstIsoTime(vararg candidates: String?): Long? = candidates.firstNotNullOfOrNull { parseIsoTime(it) }

/**
 * The feed lists exclusions both as recurring DD-MM dates and as specific YYYY-MM-DD
 * dates, so a bank holiday can be excluded even when its weekday normally runs.
 */
fun isExcludedServiceDate(
    date: LocalDate,
    excluded: Map<String, List<String>>,
): Boolean {
    val full = date.toString()
    val recurring = "${date.dayOfMonth.toString().padStart(2, '0')}-${date.monthValue.toString().padStart(2, '0')}"
    return excluded.values.any { values -> full in values || recurring in values }
}

/**
 * Converts a UK wall-clock timetable time to an instant. A local time skipped by a
 * spring DST jump is dropped rather than shifted into a departure that does not exist;
 * on a fall-back the feed gives no offset, so the earlier occurrence is used.
 */
fun timetableEpoch(
    raw: String?,
    date: LocalDate,
    zone: ZoneId = AppConstants.TIMETABLE_ZONE,
): Long? {
    val parts =
        raw
            ?.takeIf { it.length >= 5 }
            ?.split(":", limit = 2)
    val hour = parts?.getOrNull(0)?.toIntOrNull()
    val minute = parts?.getOrNull(1)?.take(2)?.toIntOrNull()
    val local =
        when {
            hour == null || minute == null -> null
            hour !in 0..23 || minute !in 0..59 -> null
            else -> date.atTime(hour, minute)
        }
    return local
        ?.takeIf { zone.rules.getValidOffsets(it).isNotEmpty() }
        ?.atZone(zone)
        ?.toInstant()
        ?.toEpochMilli()
}

/** Human-friendly "x min ago" text for the widget and UI. */
fun formatRelativeTime(
    epochMs: Long?,
    now: Long = System.currentTimeMillis(),
): String {
    if (epochMs == null) return "—"
    val seconds = ((now - epochMs) / AppConstants.SECOND_MS).coerceAtLeast(0)
    val minute = AppConstants.MINUTE_MS / AppConstants.SECOND_MS
    val hour = AppConstants.HOUR_MS / AppConstants.SECOND_MS
    val day = AppConstants.DAY_MS / AppConstants.SECOND_MS
    return when {
        seconds < 10 -> "just now"
        seconds < minute -> "${seconds}s ago"
        seconds < hour -> "${seconds / minute} min ago"
        seconds < day -> "${seconds / hour} h ago"
        else -> "${seconds / day} d ago"
    }
}
