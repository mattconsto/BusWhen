package info.travelwest.data.api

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
fun parseFirstIsoTime(vararg candidates: String?): Long? =
    candidates.firstNotNullOfOrNull { parseIsoTime(it) }

/** Human-friendly "x min ago" text for the widget and UI. */
fun formatRelativeTime(epochMs: Long?, now: Long = System.currentTimeMillis()): String {
    if (epochMs == null) return "—"
    val seconds = ((now - epochMs) / 1000).coerceAtLeast(0)
    return when {
        seconds < 10 -> "just now"
        seconds < 60 -> "${seconds}s ago"
        seconds < 3600 -> "${seconds / 60} min ago"
        seconds < 86_400 -> "${seconds / 3600} h ago"
        else -> "${seconds / 86_400} d ago"
    }
}
