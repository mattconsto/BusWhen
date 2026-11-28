package uk.consto.buswhen.widget

/** Drops filter entries no longer served by any selected stop, clearing an empty filter. */
internal fun reconcileRouteFilter(
    filter: Set<String>,
    selectedCodes: List<String>,
    linesByStop: Map<String, List<String>>,
): Set<String> {
    if (filter.isEmpty()) return emptySet()
    val available = selectedCodes.flatMap { linesByStop[it].orEmpty() }.toSet()
    return filter intersect available
}
