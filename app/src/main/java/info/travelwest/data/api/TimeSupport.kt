package info.travelwest.data.api

import info.travelwest.AppConstants
import java.time.Instant
import java.time.format.DateTimeParseException

/** Parses the ISO-8601 timestamps used by the TravelWest feeds. */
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
