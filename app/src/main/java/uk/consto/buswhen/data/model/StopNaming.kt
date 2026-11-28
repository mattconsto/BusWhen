package uk.consto.buswhen.data.model

/** Suffixes that distinguish bays/stands rather than different places. */
private val BAY_SUFFIX =
    Regex(
        """(?i)[\s,;:\-–—]*(?:bay|stand|platform|stop|gate)\s*[#:]?\s*\d+[a-z]?\s*$""",
    )

/** Suffixes that distinguish the direction of an otherwise identical stop. */
private val DIRECTION_SUFFIX =
    Regex(
        """
        (?i)[\s,;:\-–—]*
        (?: northbound | southbound | eastbound | westbound | inbound | outbound
          | n\.?\s?b\.? | s\.?\s?b\.? | e\.?\s?b\.? | w\.?\s?b\.? )
        \s*$
        """.trimIndent(),
        RegexOption.COMMENTS,
    )

/**
 * Groups stops that are really the same place split into bays or directions.
 * "Bus Station", "Bus Station Bay 2" and "Bus Station Bay 10" all share a key.
 */
fun stopFamilyName(stop: StopPointEntity): String {
    val original = stop.commonName.trim()
    var key = original
    repeat(2) {
        key = DIRECTION_SUFFIX.replace(key, "").trim()
        key = BAY_SUFFIX.replace(key, "").trim()
    }
    return key.ifEmpty { original }.lowercase()
}
