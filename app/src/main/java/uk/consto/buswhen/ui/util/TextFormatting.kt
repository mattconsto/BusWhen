package uk.consto.buswhen.ui.util

/** Common place-name suffixes shortened for the small widget display. */
private val abbreviations =
    mapOf(
        "street" to "St",
        "road" to "Rd",
        "avenue" to "Ave",
        "drive" to "Dr",
        "lane" to "Ln",
        "close" to "Cl",
        "court" to "Ct",
        "crescent" to "Cres",
        "place" to "Pl",
        "square" to "Sq",
        "terrace" to "Ter",
        "gardens" to "Gdns",
        "grove" to "Grv",
        "park" to "Pk",
        "parade" to "Pde",
        "boulevard" to "Blvd",
        "circus" to "Cir",
        "bypass" to "Byp",
        "bypas" to "Byp",
        "station" to "Stn",
    )

private val abbreviationRegex =
    Regex(
        "\\b(${abbreviations.keys.joinToString("|")})\\b",
        RegexOption.IGNORE_CASE,
    )

/** Shortens common place-name suffixes, e.g. "Nile Street" to "Nile St.". */
fun abbreviatePlaceName(text: String): String =
    abbreviationRegex.replace(text) { match ->
        abbreviations[match.value.lowercase()] ?: match.value
    }

/**
 * Keeps the full text when it fits, shortening it only when the widget is too narrow.
 * [measure] reports the rendered width in pixels, so callers can use their TextView's
 * text size. Returns the abbreviated form when even that will not fit; the TextView's
 * own ellipsis then takes over.
 */
fun fitWidgetText(
    text: String,
    availableWidthPx: Float,
    measure: (String) -> Float,
): String {
    return if (text.isEmpty() || availableWidthPx <= 0f || measure(text) <= availableWidthPx) {
        text
    } else {
        abbreviatePlaceName(text)
    }
}
