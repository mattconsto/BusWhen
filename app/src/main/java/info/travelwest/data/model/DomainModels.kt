package info.travelwest.data.model

import info.travelwest.AppConstants
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val arrivalTimeFormat = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

/** UI-ready arrival with countdown and lateness already resolved against [now]. */
data class ArrivalInfo(
    val lineName: String,
    val headsign: String,
    val scheduledEpochMs: Long?,
    val expectedEpochMs: Long?,
    val vehicleId: String?,
    val isLate: Boolean,
    val isDue: Boolean,
    val countdownMinutes: Int,
    val terminatesHere: Boolean = false,
    val isCancelled: Boolean = false,
) {
    /** True when the feed supplied at least one usable timestamp for this arrival. */
    val hasTime: Boolean get() = scheduledEpochMs != null || expectedEpochMs != null

    /** Headsign as shown in the arrivals board, with the terminator marker when applicable. */
    val displayHeadsign: String
        get() = if (terminatesHere) "$headsign · Terminates Here" else headsign

    /** Compact text used by the widget, e.g. "39  Keynsham & Bristol  3 min". */
    val widgetLabel: String
        get() = buildString {
            append(lineName.ifBlank { "?" }).append("  ")
            if (headsign.isNotBlank()) append(headsign).append("  ")
            append(countdownText)
        }

    /** Timestamp the countdown is based on (live prediction when available). */
    val countdownTargetEpochMs: Long? get() = expectedEpochMs ?: scheduledEpochMs

    /**
     * Safe display text: never a huge number when the feed omitted timestamps.
     * Matches the official site: "Due" when imminent, minutes up to 45, then absolute time.
     */
    val countdownText: String
        get() {
            if (isCancelled) return "Cancelled"
            val target = countdownTargetEpochMs ?: return "—"
            return when {
                isDue -> "Due"
                countdownMinutes > 45 -> arrivalTimeFormat.format(Instant.ofEpochMilli(target))
                else -> "$countdownMinutes min"
            }
        }
}

/** Builds [ArrivalInfo] from a cached entity. Kept pure so it is unit-testable. */
fun ArrivalEntity.toInfo(now: Long): ArrivalInfo {
    val target = expectedEpochMs ?: scheduledEpochMs
    val due = target != null && target - now < 60_000
    val minutes = if (target == null || due) 0 else (((target - now) + 59_999) / 60_000).toInt().coerceAtLeast(0)
    val late = expectedEpochMs != null && scheduledEpochMs != null &&
        (expectedEpochMs - scheduledEpochMs) > AppConstants.LATE_THRESHOLD_MS
    return ArrivalInfo(
        lineName = lineName,
        headsign = headsign,
        scheduledEpochMs = scheduledEpochMs,
        expectedEpochMs = expectedEpochMs,
        vehicleId = vehicleId,
        isLate = late,
        isDue = due,
        countdownMinutes = minutes,
        terminatesHere = terminatesHere,
        isCancelled = cancelled,
    )
}

/** Recalculates a countdown from stored timestamps without touching the network. */
fun ArrivalInfo.withNow(now: Long): ArrivalInfo {
    val diff = countdownTargetEpochMs?.let { it - now }
    val due = diff != null && diff < 60_000
    val minutes = if (diff == null || due) 0 else ((diff + 59_999) / 60_000).toInt().coerceAtLeast(0)
    return copy(isDue = due, countdownMinutes = minutes)
}

/** Groups RTI vehicle IDs by line so the live-bus request can filter to this stop's buses. */
fun vehiclesByLine(arrivals: List<ArrivalInfo>): Map<String, List<String>> =
    arrivals
        .filter { it.lineName.isNotBlank() && !it.vehicleId.isNullOrBlank() && !it.isCancelled }
        .groupBy({ it.lineName }, { it.vehicleId!! })
        .mapValues { entry -> entry.value.distinct() }

data class StopArrivals(
    val stopName: String,
    val notice: String?,
    val arrivals: List<ArrivalInfo>,
    val fetchedAt: Long,
)

data class BusOnMap(
    val vehicleId: String,
    val latitude: Double,
    val longitude: Double,
    val lastUpdated: Long?,
    val destinationAtcoCode: String?,
    val originAtcoCode: String?,
    val lineName: String,
    /** Compass bearing in degrees, or null until the bus has been seen moving. */
    val headingDegrees: Float? = null,
)
