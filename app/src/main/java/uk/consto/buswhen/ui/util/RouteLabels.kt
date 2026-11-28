package uk.consto.buswhen.ui.util

import uk.consto.buswhen.data.model.RouteInfo
import uk.consto.buswhen.data.model.StopPointEntity

/**
 * Routes with the same line and stop sequence offer the same journey even when their
 * service codes or polylines differ, so the stop sheet only needs one chip for them.
 * A terminus has no future stops to catch, so it is left out entirely.
 * Returns positions into [routes] so the caller can keep using the full route list.
 */
internal fun routeChipIndices(
    routes: List<RouteInfo>,
    currentStopCode: String,
): List<Int> {
    val seen = mutableSetOf<Pair<String, List<String>>>()
    val visibleIndices =
        routes.indices.filter { index ->
            val route = routes[index]
            route.futureStops.isNotEmpty() && seen.add(route.lineName to route.allStopCodes)
        }
    val visible = visibleIndices.map { routes[it] }
    return visibleIndices
        .sortedWith { a, b ->
            val aRoute = routes[a]
            val bRoute = routes[b]
            naturalCompare(
                routeChipLabel(aRoute, visible.filter { it.lineName == aRoute.lineName }, currentStopCode),
                routeChipLabel(bRoute, visible.filter { it.lineName == bRoute.lineName }, currentStopCode),
            ).takeIf { it != 0 } ?: a.compareTo(b)
        }
}

/** Direction is only useful when another candidate shares the stop's name. */
private fun stopLabel(
    stop: StopPointEntity?,
    peers: List<StopPointEntity?> = emptyList(),
): String? {
    val name = stop?.commonName?.trim().takeUnless { it.isNullOrBlank() } ?: return null
    val indicator = stop?.indicator?.trim().takeUnless { it.isNullOrBlank() }
    val ambiguous =
        peers.any { peer ->
            peer != null && peer.atcoCode != stop?.atcoCode && peer.commonName.trim() == name
        }
    return if (indicator != null && ambiguous) "$name ($indicator)" else name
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

private fun firstDivergentIndex(lists: List<List<StopPointEntity>>): Int? {
    val longest = lists.maxOfOrNull { it.size } ?: return null
    return (0 until longest).firstOrNull { i ->
        lists.map { it.getOrNull(i)?.atcoCode }.distinct().size > 1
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
    val lastStops = group.map { it.allStops.lastOrNull() }
    val destinations = lastStops.map { stopLabel(it, lastStops) }
    val label =
        if (destinations.distinct().size > 1) {
            stopLabel(route.allStops.lastOrNull(), lastStops) ?: route.destination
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
    val candidates =
        firstDivergentIndex(after)?.let { index -> after.map { it.getOrNull(index) } }
    val label = candidates?.let { stopLabel(it.getOrNull(targetIndex), it) }
    return if (label.isNullOrBlank()) line else "$line - via $label"
}

private fun fromOrViaLabel(
    before: List<List<StopPointEntity>>,
    targetIndex: Int,
    line: String,
): String? {
    if (before.map { stops -> stops.map { it.atcoCode } }.distinct().size <= 1) return null
    val firstStops = before.map { it.firstOrNull() }
    val starts = firstStops.map { stopLabel(it, firstStops) }
    val distinctStarts = starts.distinct().size > 1
    val label =
        if (distinctStarts) {
            stopLabel(firstStops.getOrNull(targetIndex), firstStops)
        } else {
            firstDivergentIndex(before)?.let { index ->
                val candidates = before.map { it.getOrNull(index) }
                stopLabel(candidates.getOrNull(targetIndex), candidates)
            }
        }
    val prefix = if (distinctStarts) "from" else "via"
    return if (label.isNullOrBlank()) line else "$line - $prefix $label"
}
