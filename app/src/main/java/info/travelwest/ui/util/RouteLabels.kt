package info.travelwest.ui.util

import info.travelwest.data.model.RouteInfo
import info.travelwest.data.model.StopPointEntity

/**
 * Routes with the same line and stop sequence offer the same journey even when their
 * service codes or polylines differ, so the stop sheet only needs one chip for them.
 * A terminus has no future stops to catch, so it is left out entirely.
 * Returns positions into [routes] so the caller can keep using the full route list.
 */
internal fun routeChipIndices(routes: List<RouteInfo>): List<Int> {
    val seen = mutableSetOf<Pair<String, List<String>>>()
    return routes.indices.filter { index ->
        val route = routes[index]
        route.futureStops.isNotEmpty() && seen.add(route.lineName to route.allStopCodes)
    }
}

private fun stopLabel(stop: StopPointEntity?): String? {
    val name = stop?.commonName?.trim().takeUnless { it.isNullOrBlank() } ?: return null
    val indicator = stop?.indicator?.trim().takeUnless { it.isNullOrBlank() }
    return if (indicator != null) "$name ($indicator)" else name
}

private fun stopsAfter(
    route: RouteInfo,
    currentStopCode: String,
): List<StopPointEntity> {
    val index = route.indexOf(currentStopCode)
    return if (index >= 0) route.allStops.drop(index + 1) else emptyList()
}

private fun stopsBefore(
    route: RouteInfo,
    currentStopCode: String,
): List<StopPointEntity> {
    val index = route.indexOf(currentStopCode)
    return if (index >= 0) route.allStops.take(index) else emptyList()
}

private fun firstDivergent(
    lists: List<List<StopPointEntity>>,
    targetIndex: Int,
): StopPointEntity? {
    val longest = lists.maxOfOrNull { it.size }
    return if (longest == null) {
        null
    } else {
        (0 until longest).firstNotNullOfOrNull { i ->
            val codes = lists.map { it.getOrNull(i)?.atcoCode }
            if (codes.distinct().size > 1) lists[targetIndex].getOrNull(i) else null
        }
    }
}

/**
 * Builds a short chip label for one route. Uses only the line number when unique among
 * routes sharing that number; otherwise adds at most one qualifier:
 *  - "X" when route descriptions give distinct destinations
 *  - "to X" when the last stops differ
 *  - "via X" when the stops after the current stop differ
 *  - "from X" when the routes start differently, otherwise "via X" for an earlier difference
 */
fun routeChipLabel(
    route: RouteInfo,
    group: List<RouteInfo>,
    currentStopCode: String,
): String {
    val line = route.lineName.ifBlank { route.serviceCode }
    if (group.size <= 1) return line
    val targetIndex = group.indexOfFirst { it === route }.coerceAtLeast(0)
    val after = group.map { stopsAfter(it, currentStopCode) }
    val before = group.map { stopsBefore(it, currentStopCode) }
    return describedLabel(route, group, line)
        ?: terminusLabel(route, group, line)
        ?: viaLabel(after, targetIndex, line)
        ?: fromOrViaLabel(before, targetIndex, line)
        ?: line
}

private fun describedLabel(
    route: RouteInfo,
    group: List<RouteInfo>,
    line: String,
): String? {
    if (route.isLoop) return null
    // Prefer the concise destination from the route description. It is usually just
    // the terminus name ("Roundhill") rather than the full last stop with its
    // indicator ("Roundhill Grove (S-bound)"), and reads well without a prefix.
    val described = group.map { it.destination?.takeIf { value -> value.isNotBlank() } }
    return if (described.all { it != null } && described.distinct().size > 1) {
        "$line - ${route.destination}"
    } else {
        null
    }
}

private fun terminusLabel(
    route: RouteInfo,
    group: List<RouteInfo>,
    line: String,
): String? {
    if (route.isLoop) return null
    val destinations = group.map { stopLabel(it.allStops.lastOrNull()) }
    val label =
        if (destinations.distinct().size > 1) {
            stopLabel(route.allStops.lastOrNull()) ?: route.destination
        } else {
            null
        }
    return when {
        label == null -> null
        label.isBlank() -> line
        else -> "$line - to $label"
    }
}

private fun viaLabel(
    after: List<List<StopPointEntity>>,
    targetIndex: Int,
    line: String,
): String? {
    if (after.map { stops -> stops.map { it.atcoCode } }.distinct().size <= 1) return null
    val label = stopLabel(firstDivergent(after, targetIndex))
    return if (label.isNullOrBlank()) line else "$line - via $label"
}

private fun fromOrViaLabel(
    before: List<List<StopPointEntity>>,
    targetIndex: Int,
    line: String,
): String? {
    if (before.map { stops -> stops.map { it.atcoCode } }.distinct().size <= 1) return null
    val starts = before.map { stopLabel(it.firstOrNull()) }
    val distinctStarts = starts.distinct().size > 1
    val label =
        if (distinctStarts) {
            stopLabel(before[targetIndex].firstOrNull())
        } else {
            stopLabel(firstDivergent(before, targetIndex))
        }
    val prefix = if (distinctStarts) "from" else "via"
    return if (label.isNullOrBlank()) line else "$line - $prefix $label"
}
