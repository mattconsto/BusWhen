package uk.consto.buswhen.data.model

import uk.consto.buswhen.AppConstants
import uk.consto.buswhen.ui.util.abbreviatePlaceName
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val arrivalTimeFormat =
    DateTimeFormatter.ofPattern(
        AppConstants.TIME_FORMAT,
    ).withZone(AppConstants.TIMETABLE_ZONE)
private val widgetTimeFormat =
    DateTimeFormatter.ofPattern(
        AppConstants.TIME_FORMAT,
    ).withZone(AppConstants.TIMETABLE_ZONE)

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
    /** From the published timetable rather than a live prediction. */
    val isTimetabled: Boolean = false,
    val operator: String? = null,
) {
    /** True when the feed supplied at least one usable timestamp for this arrival. */
    val hasTime: Boolean get() = scheduledEpochMs != null || expectedEpochMs != null

    /** Headsign as shown in the arrivals board, with the terminator marker when applicable. */
    val displayHeadsign: String
        get() {
            val base = headsign.ifBlank { if (isTimetabled) "Timetabled Bus" else "" }
            return if (terminatesHere) "$base · Terminates Here" else base
        }

    /** Widget text uses absolute times only, e.g. "39  Keynsham & Bristol  17:42". */
    val widgetLabel: String
        get() =
            buildString {
                append(lineName.ifBlank { "?" }).append("  ")
                val label = headsign.ifBlank { if (isTimetabled) "Timetabled" else "" }
                if (label.isNotBlank()) append(abbreviatePlaceName(label)).append("  ")
                append(
                    if (isCancelled) {
                        "Cancelled"
                    } else {
                        countdownTargetEpochMs?.let { widgetTimeFormat.format(Instant.ofEpochMilli(it)) } ?: "—"
                    },
                )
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
    val due = target != null && target - now < AppConstants.DUE_THRESHOLD_MS
    val minutes =
        if (target == null || due) {
            0
        } else {
            (((target - now) + AppConstants.MINUTE_MS - 1) / AppConstants.DUE_THRESHOLD_MS).toInt().coerceAtLeast(
                0,
            )
        }
    val late =
        expectedEpochMs != null && scheduledEpochMs != null &&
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
    val due = diff != null && diff < AppConstants.DUE_THRESHOLD_MS
    val minutes =
        if (diff == null || due) {
            0
        } else {
            ((diff + AppConstants.MINUTE_MS - 1) / AppConstants.DUE_THRESHOLD_MS).toInt().coerceAtLeast(
                0,
            )
        }
    return copy(isDue = due, countdownMinutes = minutes)
}

/** Groups RTI vehicle IDs by line so the live-bus request can filter to this stop's buses. */
fun vehiclesByLine(arrivals: List<ArrivalInfo>): Map<String, List<String>> =
    arrivals
        .filter { it.lineName.isNotBlank() && !it.vehicleId.isNullOrBlank() && !it.isCancelled }
        .groupBy({ it.lineName }, { it.vehicleId!! })
        .mapValues { entry -> entry.value.distinct() }

/**
 * Latest live prediction per line. A route with no live bus must not be hidden by
 * another route's prediction, so the cutoff is kept per line rather than per stop.
 */
fun latestLiveEpochByLine(arrivals: List<ArrivalInfo>): Map<String, Long> =
    arrivals
        .filterNot { it.isTimetabled }
        .mapNotNull { arrival ->
            listOfNotNull(arrival.scheduledEpochMs, arrival.expectedEpochMs)
                .maxOrNull()
                ?.let { arrival.lineName to it }
        }
        .groupBy({ it.first }, { it.second })
        .mapValues { entry -> entry.value.maxOf { it } }

/** Whether this arrival belongs on the board for [date]; unscheduled rows stay on today. */
fun ArrivalInfo.occursOn(
    date: LocalDate,
    zone: ZoneId = AppConstants.TIMETABLE_ZONE,
): Boolean {
    val epoch = if (isTimetabled) scheduledEpochMs else countdownTargetEpochMs
    val arrivalDate = epoch?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    return arrivalDate?.let { it == date } ?: (date == LocalDate.now())
}

/** Dates that actually have a live bus, attributed by arrival time so 00:09 lands correctly. */
fun liveServiceDates(
    arrivals: List<ArrivalInfo>,
    zone: ZoneId = AppConstants.TIMETABLE_ZONE,
): Set<LocalDate> =
    arrivals
        .filterNot { it.isTimetabled }
        .mapNotNull { it.countdownTargetEpochMs }
        .map { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        .toSet()

/** Cached snapshot of one stop; [fetchedAt] lets callers label stale boards. */
data class StopArrivals(
    val stopName: String,
    val notice: String?,
    val arrivals: List<ArrivalInfo>,
    val fetchedAt: Long,
)

/** Live vehicle with endpoints retained so the map can colour by route. */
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
