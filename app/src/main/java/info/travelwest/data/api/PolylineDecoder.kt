package info.travelwest.data.api

import info.travelwest.AppConstants
import info.travelwest.data.model.MapPoint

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
        byte = encoded[index++].code - 63
        result = result or ((byte and 0x1f) shl shift)
        shift += 5
    } while (byte >= 0x20)
    val value = if (result and 1 != 0) (result shr 1).inv() else result shr 1
    return value to index
}
