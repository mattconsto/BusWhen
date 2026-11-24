package info.travelwest.ui.util

import info.travelwest.data.model.RouteInfo
import info.travelwest.data.model.StopPointEntity

private fun stopLabel(stop: StopPointEntity?): String? {
    val name = stop?.commonName?.trim().takeUnless { it.isNullOrBlank() } ?: return null
    val indicator = stop?.indicator?.trim().takeUnless { it.isNullOrBlank() }
    return if (indicator != null) "$name ($indicator)" else name
}

private fun stopsAfter(route: RouteInfo, currentStopCode: String): List<StopPointEntity> {
    val index = route.indexOf(currentStopCode)
    return if (index >= 0) route.allStops.drop(index + 1) else emptyList()
}

private fun stopsBefore(route: RouteInfo, currentStopCode: String): List<StopPointEntity> {
    val index = route.indexOf(currentStopCode)
    return if (index >= 0) route.allStops.take(index) else emptyList()
}

private fun firstDivergent(
    lists: List<List<StopPointEntity>>,
    targetIndex: Int,
): StopPointEntity? {
    val longest = lists.maxOfOrNull { it.size } ?: return null
    for (i in 0 until longest) {
        val codes = lists.map { it.getOrNull(i)?.atcoCode }
        if (codes.distinct().size > 1) return lists[targetIndex].getOrNull(i)
    }
    return null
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

    if (!route.isLoop) {
        // Prefer the concise destination from the route description. It is usually just
        // the terminus name ("Roundhill") rather than the full last stop with its
        // indicator ("Roundhill Grove (S-bound)"), and reads well without a prefix.
        val described = group.map { it.destination?.takeIf { value -> value.isNotBlank() } }
        if (described.all { it != null } && described.distinct().size > 1) {
            return "$line - ${route.destination}"
        }
        val destinations = group.map { stopLabel(it.allStops.lastOrNull()) }
        if (destinations.distinct().size > 1) {
            val label = stopLabel(route.allStops.lastOrNull()) ?: route.destination
            return if (label.isNullOrBlank()) line else "$line - to $label"
        }
    }

    val after = group.map { stopsAfter(it, currentStopCode) }
    if (after.map { stops -> stops.map { it.atcoCode } }.distinct().size > 1) {
        val label = stopLabel(
            firstDivergent(after, group.indexOfFirst { it === route }.coerceAtLeast(0)),
        )
        return if (label.isNullOrBlank()) line else "$line - via $label"
    }

    val before = group.map { stopsBefore(it, currentStopCode) }
    if (before.map { stops -> stops.map { it.atcoCode } }.distinct().size > 1) {
        val targetIndex = group.indexOfFirst { it === route }.coerceAtLeast(0)
        val starts = before.map { stopLabel(it.firstOrNull()) }
        if (starts.distinct().size > 1) {
            val label = stopLabel(before[targetIndex].firstOrNull())
            return if (label.isNullOrBlank()) line else "$line - from $label"
        }
        val label = stopLabel(firstDivergent(before, targetIndex))
        return if (label.isNullOrBlank()) line else "$line - via $label"
    }

    return line
}
