package info.travelwest

import java.time.ZoneId

/** Brand colours shared by the app theme, the map and the widget. */
object BrandColors {
    const val PRIMARY: Long = 0xFF1565C0
    const val PRIMARY_DARK: Long = 0xFF0B1F52
    const val BACKGROUND_LIGHT: Long = 0xFFF0F5FC
}

/** Public endpoints and timing constants for TravelWest Live. */
object AppConstants {
    /** Timetables are UK wall-clock times regardless of where the phone is set. */
    val TIMETABLE_ZONE: ZoneId = ZoneId.of("Europe/London")

    const val NAPTAN_URL = "https://naptan.api.dft.gov.uk/v1/access-nodes?dataFormat=xml&atcoAreaCodes="

    fun naptanUrl(areaCodes: List<String>): String = NAPTAN_URL + areaCodes.joinToString(",")

    /** Feeds larger than this are downloaded only after user confirmation. */
    const val MAX_AUTO_NAPTAN_BYTES = 5L * 1024 * 1024

    const val DEFAULT_NAPTAN_AREAS = "010,017,018,019,160,360,460,920"
    const val API_BASE_URL = "https://jp-api.travelwest.info/"
    const val ROUTE_API_BASE_URL = "https://travelwestapi.azurewebsites.net/"
    const val JSON_MEDIA_TYPE = "application/json"

    // AGP decompresses *.gz assets at build time, so the APK contains plain naptan.xml.
    const val NAPTAN_ASSET = "naptan.xml"

    /** An expected arrival more than this far after schedule is treated as late. */
    const val LATE_THRESHOLD_MS = 60_000L

    /** Widgets never use the network directly; this worker refreshes the cache. */
    const val WIDGET_REFRESH_MINUTES = 15L

    /** Fallback map centre (Bristol / Bath area) when location is unavailable. */
    const val DEFAULT_LAT = 51.4545
    const val DEFAULT_LON = -2.5879
    const val DEFAULT_ZOOM = 12.0

    /** Bounds for every map; zoom past the tile source's native max is overzoom. */
    const val MIN_MAP_ZOOM = 3.0
    const val MAX_MAP_ZOOM = 21.0

    /** Zoom used when the location button recentres the map. */
    const val LOCATION_ZOOM = 17.5

    /** Time units. */
    const val SECOND_MS = 1_000L
    const val MINUTE_MS = 60_000L
    const val HOUR_MS = 3_600_000L
    const val DAY_MS = 86_400_000L

    /** An arrival inside this window is shown as due. */
    const val DUE_THRESHOLD_MS = MINUTE_MS

    /** Live and timetabled departures closer than this are treated as the same bus. */
    const val ARRIVAL_DEDUPE_WINDOW_MS = 120_000L

    /** Safety cap on parsing/downloading a NaPTAN feed. */
    const val MAX_FEED_BYTES = 100L * 1024 * 1024

    /** Number of visible stops considered when sampling markers. */
    const val STOP_SAMPLE_POOL = 4000

    /** Max number of missing route stops fetched from the stop API. */
    const val MAX_MISSING_STOPS_PER_ROUTE = 10

    /** A route whose endpoints are within this distance may be a loop. */
    const val LOOP_ENDPOINT_MAX_KM = 2.0

    /** Google encoded polylines store lat/lng scaled by 1e5. */
    const val POLYLINE_SCALE = 1e5

    /** Search results shown in the map search dropdown. */
    const val SEARCH_RESULT_LIMIT = 60

    /** Stops sharing a name/bay group within this radius are offered as alternatives. */
    const val EQUIVALENT_STOP_RADIUS_KM = 0.3
    const val MAX_EQUIVALENT_STOP_CANDIDATES = 1000

    /** Settings ranges. The map always keeps at least 20% of the stop screen. */
    const val MIN_STOP_PANEL_SPLIT = 0.2f
    const val MAX_STOP_PANEL_SPLIT = 0.8f
    const val MIN_STOPS_ON_MAP = 100
    const val MAX_STOPS_ON_MAP = 2000
    const val DEFAULT_STOPS_ON_MAP = 1000
    const val MAX_ARRIVAL_REFRESH_MINUTES = 60

    /** Map behaviour. */
    const val DETAIL_MAP_ZOOM = 14.0
    const val SIMPLE_STOP_ZOOM = 15.0
    const val CLUSTER_DISTANCE_DP = 44f
    const val MAP_ANIMATION_MS = 700L
    const val FOLLOW_SUPPRESS_MS = 800L

    /** Slow-changing metadata is cached for a day; live RTI is only deduped briefly. */
    const val METADATA_CACHE_TTL_MS = 24L * 60 * 60 * 1000
    const val RTI_DEDUPE_WINDOW_MS = 30_000L
    const val METADATA_CONCURRENCY = 2

    /** Background cadence. */
    const val CLOCK_TICK_MS = 10_000L
    const val WIDGET_TICK_INTERVAL_MS = MINUTE_MS
    const val FLOW_SUBSCRIPTION_TIMEOUT_MS = 5_000L

    const val TIME_FORMAT = "HH:mm"
}
