package info.travelwest

/** Public endpoints and timing constants for TravelWest Live. */
object AppConstants {
    const val NAPTAN_URL =
        "https://naptan.api.dft.gov.uk/v1/access-nodes?atcoAreaCodes=010,017,018,019,160,360,460,920&dataFormat=xml"
    const val API_BASE_URL = "https://jp-api.travelwest.info/"
    const val NAPTAN_ASSET = "naptan.xml.gz"

    /** An expected arrival more than this far after schedule is treated as late. */
    const val LATE_THRESHOLD_MS = 60_000L

    /** Widgets never use the network directly; this worker refreshes the cache. */
    const val WIDGET_REFRESH_MINUTES = 15L

    /** Fallback map centre (Bristol / Bath area) when location is unavailable. */
    const val DEFAULT_LAT = 51.4545
    const val DEFAULT_LON = -2.5879
    const val DEFAULT_ZOOM = 12.0
}
