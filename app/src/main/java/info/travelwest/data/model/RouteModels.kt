package info.travelwest.data.model

import kotlinx.serialization.Serializable



@Serializable
data class StopServicesResponse(val stops: List<StopServiceDto> = emptyList())

@Serializable
data class StopServiceDto(
    val atco_code: String? = null,
    val services_list: String? = null,
    val line_name_list: String? = null,
    val common_name: String? = null,
    val indicator: String? = null,
    val lat: String? = null,
    val lng: String? = null,
)

@Serializable
data class BusServicesResponse(val bus_services: List<BusServiceDto> = emptyList())

@Serializable
data class BusServiceDto(
    val line_name: String? = null,
    val direction: String? = null,
    val service_code: String? = null,
    val google_geom: List<String>? = null,
    val description: String? = null,
    val dir_route_desc: String? = null,
    val stops_list_aggr: String? = null,
    val op_name: String? = null,
)

@Serializable
data class TimetableEntryDto(
    val service: String? = null,
    val service_code: String? = null,
    val schedule_type: String? = null,
    val days_of_operation: List<String> = emptyList(),
    val arrivals: List<String?> = emptyList(),
)

data class MapPoint(val latitude: Double, val longitude: Double)

/** A scheduled route through the selected stop, with its remaining stops and geometry. */
data class RouteInfo(
    val lineName: String,
    val direction: String,
    val serviceCode: String,
    val description: String?,
    val operator: String?,
    val allStopCodes: List<String>,
    val futureStops: List<StopPointEntity>,
    /** Separate polyline segments; joining them would create false straight connectors. */
    val geometry: List<List<MapPoint>>,
    /** Every stop on the route in order, used to disambiguate duplicate line numbers. */
    val allStops: List<StopPointEntity> = emptyList(),
    val isLoop: Boolean = false,
) {
    /** Short destination from the route description. */
    val destination: String?
        get() = description?.split(" - ")?.lastOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    /** Index of [stopCode] in this route, or -1 if absent. */
    fun indexOf(stopCode: String): Int = allStopCodes.indexOf(stopCode)
}

/**
 * The published timetable has no destination field. Where a route at this stop does,
 * use it instead of a generic "Timetabled Bus" label. This is real route metadata,
 * not invented timetable data; blank headsigns stay blank if no route matches.
 */
fun ArrivalInfo.withTimetableDestination(routes: List<RouteInfo>, stopCode: String): ArrivalInfo {
    if (!isTimetabled || headsign.isNotBlank()) return this
    val route = routes.firstOrNull {
        it.lineName.equals(lineName, ignoreCase = true) && stopCode in it.allStopCodes
    }
    val destination = route?.destination?.takeIf { it.isNotBlank() }
    return if (destination == null) this else copy(headsign = destination)
}

data class RouteData(val routes: List<RouteInfo>)
