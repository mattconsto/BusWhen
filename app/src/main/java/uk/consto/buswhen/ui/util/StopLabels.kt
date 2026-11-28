package uk.consto.buswhen.ui.util

import uk.consto.buswhen.data.model.StopPointEntity

/** "Name · Direction" label used everywhere except lat/long tooltips. */
fun stopDisplayName(stop: StopPointEntity): String {
    val parts =
        listOfNotNull(
            stop.commonName.trim().takeIf { it.isNotEmpty() },
            stop.indicator?.trim()?.takeIf { it.isNotEmpty() },
        )
    return parts.joinToString(" · ").ifEmpty { stop.atcoCode }
}

private val naturalTokens = Regex("""\d+|\D+""")

/** Case-insensitive comparison where digit runs compare numerically ("Bay 2" < "Bay 10"). */
fun naturalCompare(
    a: String,
    b: String,
): Int {
    val left = naturalTokens.findAll(a).map { it.value }.toList()
    val right = naturalTokens.findAll(b).map { it.value }.toList()
    for (i in 0 until minOf(left.size, right.size)) {
        val x = left[i]
        val y = right[i]
        val result =
            if (x.first().isDigit() && y.first().isDigit()) {
                val xn = x.trimStart('0').ifEmpty { "0" }
                val yn = y.trimStart('0').ifEmpty { "0" }
                if (xn.length != yn.length) xn.length.compareTo(yn.length) else xn.compareTo(yn)
            } else {
                x.lowercase().compareTo(y.lowercase())
            }
        if (result != 0) return result
    }
    return left.size.compareTo(right.size)
}

/** Natural ordering for stop lists, falling back to the AtcoCode for identical labels. */
val naturalStopOrder =
    Comparator<StopPointEntity> { a, b ->
        naturalCompare(stopDisplayName(a), stopDisplayName(b))
            .takeIf { it != 0 } ?: a.atcoCode.compareTo(b.atcoCode)
    }
