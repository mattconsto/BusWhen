package uk.consto.buswhen.data.api

import uk.consto.buswhen.AppConstants
import uk.consto.buswhen.data.model.MapPoint

private const val ASCII_OFFSET = 63
private const val VALUE_MASK = 0x1f
private const val CONTINUATION_BIT = 0x20
private const val SHIFT_STEP = 5

/** Decodes Google's encoded polyline format used by the route geometry field. */
fun decodePolyline(encoded: String): List<MapPoint> {
    val points = mutableListOf<MapPoint>()
    var index = 0
    var lat = 0
    var lng = 0
    while (index < encoded.length) {
        val latDelta = decodeNext(encoded, index)
        index = latDelta.second
        lat += latDelta.first
        val lngDelta = decodeNext(encoded, index)
        index = lngDelta.second
        lng += lngDelta.first
        points.add(MapPoint(lat / AppConstants.POLYLINE_SCALE, lng / AppConstants.POLYLINE_SCALE))
    }
    return points
}

/** Returns the decoded delta and the index just after it. */
private fun decodeNext(
    encoded: String,
    start: Int,
): Pair<Int, Int> {
    var index = start
    var result = 0
    var shift = 0
    var byte: Int
    do {
        if (index >= encoded.length) break
        byte = encoded[index++].code - ASCII_OFFSET
        result = result or ((byte and VALUE_MASK) shl shift)
        shift += SHIFT_STEP
    } while (byte >= CONTINUATION_BIT)
    val value = if (result and 1 != 0) (result shr 1).inv() else result shr 1
    return value to index
}
