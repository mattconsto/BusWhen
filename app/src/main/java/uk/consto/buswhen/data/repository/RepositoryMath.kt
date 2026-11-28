package uk.consto.buswhen.data.repository

import uk.consto.buswhen.AppConstants
import uk.consto.buswhen.data.api.isExcludedServiceDate
import uk.consto.buswhen.data.model.ArrivalEntity
import uk.consto.buswhen.data.model.ArrivalInfo
import uk.consto.buswhen.data.model.StopPointEntity
import uk.consto.buswhen.data.model.TimetableEntryDto
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

/** Great-circle distance in km, used to verify that a route's endpoints really loop back. */
internal fun distanceKm(
    lat1: Double,
    lon1: Double,
    lat2: Double,
    lon2: Double,
): Double {
    val radius = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a =
        Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
            Math.sin(dLon / 2) * Math.sin(dLon / 2)
    return 2 * radius * Math.asin(Math.sqrt(a))
}

/** First date in [direction] with a timetable service or a live bus, within the window. */
internal fun adjacentServiceDate(
    from: LocalDate,
    direction: DayDirection,
    liveDates: Set<LocalDate>,
    entries: List<TimetableEntryDto>,
    maxDays: Int = 31,
): LocalDate? {
    val step = if (direction == DayDirection.NEXT) 1 else -1
    return (1..maxDays)
        .map { from.plusDays((step * it).toLong()) }
        .firstOrNull { date -> date in liveDates || entries.hasServiceOn(date) }
}

private fun List<TimetableEntryDto>.hasServiceOn(date: LocalDate): Boolean {
    val day = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    return any { entry ->
        !isExcludedServiceDate(date, entry.excludedServiceDates) &&
            entry.daysOfOperation.any { it.equals(day, ignoreCase = true) } &&
            entry.arrivals.any { !it.isNullOrBlank() }
    }
}

/** Appends timetabled departures after the last live prediction of their own line. */
internal fun mergeTimetabledArrivals(
    live: List<ArrivalInfo>,
    timetabled: List<ArrivalInfo>,
): List<ArrivalInfo> {
    val lastLiveByLine =
        live
            .filterNot { it.isTimetabled }
            .mapNotNull { arrival ->
                arrival.countdownTargetEpochMs?.let { arrival.lineName to it }
            }
            .groupBy({ it.first }, { it.second })
            .mapValues { entry -> entry.value.maxOf { it } }
    val extras =
        timetabled.filter { candidate ->
            val scheduled = candidate.scheduledEpochMs ?: return@filter false
            val lastLive = lastLiveByLine[candidate.lineName]
            (lastLive == null || scheduled > lastLive) &&
                live.none { arrival ->
                    arrival.lineName == candidate.lineName &&
                        arrival.scheduledEpochMs != null &&
                        abs(arrival.scheduledEpochMs - scheduled) < AppConstants.ARRIVAL_DEDUPE_WINDOW_MS
                }
        }
    return (live + extras).sortedBy { it.countdownTargetEpochMs ?: Long.MAX_VALUE }
}

/** Initial compass bearing from one coordinate to another, in degrees clockwise from north. */
internal fun bearingDegrees(
    lat1: Double,
    lon1: Double,
    lat2: Double,
    lon2: Double,
): Double {
    val phi1 = Math.toRadians(lat1)
    val phi2 = Math.toRadians(lat2)
    val deltaLambda = Math.toRadians(lon2 - lon1)
    val y = Math.sin(deltaLambda) * Math.cos(phi2)
    val x =
        Math.cos(phi1) * Math.sin(phi2) -
            Math.sin(phi1) * Math.cos(phi2) * Math.cos(deltaLambda)
    return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0
}

/** Identity used to spot an arrival that has vanished between refreshes. */
internal fun arrivalKey(entity: uk.consto.buswhen.data.model.ArrivalEntity): String =
    listOf(
        entity.lineName,
        entity.stopName.ifBlank { entity.stopCode },
        entity.scheduledEpochMs?.toString().orEmpty(),
    ).joinToString("|")

/**
 * Carries forward arrivals that disappeared from the feed so they can be shown as
 * cancelled. They persist across refreshes until the service reappears or its
 * scheduled time has passed.
 */
internal fun mergeArrivalsAfterRefresh(
    previous: List<uk.consto.buswhen.data.model.ArrivalEntity>,
    current: List<uk.consto.buswhen.data.model.ArrivalEntity>,
    now: Long,
): List<uk.consto.buswhen.data.model.ArrivalEntity> {
    val currentKeys = current.map(::arrivalKey).toSet()
    val carried =
        previous
            .filterNot { arrivalKey(it) in currentKeys }
            .filter { it.scheduledEpochMs != null && it.scheduledEpochMs > now }
            .map { it.copy(cancelled = true, fetchedAt = now) }

    val merged = LinkedHashMap<String, uk.consto.buswhen.data.model.ArrivalEntity>()
    (carried + current).forEach { merged[arrivalKey(it)] = it }
    return merged.values.toList()
}

/**
 * Keeps every favourite and fills the remaining marker slots with a stable,
 * pseudo-random selection of the other visible stops. Sorting by the deterministic
 * AtcoCode hash means the same viewport always produces the same sample.
 */
internal fun sampleVisibleStops(
    visibleFavourites: List<StopPointEntity>,
    candidates: List<StopPointEntity>,
    favouriteCodes: Set<String>,
    limit: Int,
): List<StopPointEntity> {
    val remaining = (limit - visibleFavourites.size).coerceAtLeast(0)
    if (remaining == 0) return visibleFavourites
    val sampled =
        candidates.asSequence()
            .filterNot { it.atcoCode in favouriteCodes }
            .sortedBy { it.atcoCode.hashCode() }
            .take(remaining)
            .toList()
    return visibleFavourites + sampled
}

/** Stop metadata uses "in"/"out" while the service API uses "inbound"/"outbound". */
internal fun normalizeDirection(value: String): String =
    when (value.trim().lowercase()) {
        "in" -> "inbound"
        "out" -> "outbound"
        else -> value.trim().lowercase()
    }

/** Guards against a corrupted or malicious feed expanding without bound. */
internal fun copyWithLimit(
    input: java.io.InputStream,
    output: java.io.OutputStream,
    maxBytes: Long = AppConstants.MAX_FEED_BYTES,
) {
    val buffer = ByteArray(16 * 1024)
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) error("Feed exceeded the $maxBytes byte safety limit")
        output.write(buffer, 0, read)
    }
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }
