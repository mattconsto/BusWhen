package uk.consto.buswhen.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
/** Wire envelope; names mirror the route API JSON keys. */
data class StopServicesResponse(val stops: List<StopServiceDto> = emptyList())

@Serializable
data class StopServiceDto(
    @SerialName("atco_code") val atcoCode: String? = null,
    @SerialName("services_list") val servicesList: String? = null,
    @SerialName("line_name_list") val lineNameList: String? = null,
    @SerialName("common_name") val commonName: String? = null,
    val indicator: String? = null,
    val lat: String? = null,
    val lng: String? = null,
)

@Serializable
data class BusServicesResponse(
    @SerialName("bus_services") val busServices: List<BusServiceDto> = emptyList(),
)

@Serializable
/** One scheduled service with its geometry and ordered stops. */
data class BusServiceDto(
    @SerialName("line_name") val lineName: String? = null,
    val direction: String? = null,
    @SerialName("service_code") val serviceCode: String? = null,
    @SerialName("google_geom") val googleGeom: List<String>? = null,
    val description: String? = null,
    @SerialName("dir_route_desc") val dirRouteDesc: String? = null,
    @SerialName("stops_list_aggr") val stopsListAggr: String? = null,
    @SerialName("op_name") val opName: String? = null,
)

@Serializable
/** Published schedule; operation days are full weekday names. */
data class TimetableEntryDto(
    val service: String? = null,
    @SerialName("service_code") val serviceCode: String? = null,
    @SerialName("schedule_type") val scheduleType: String? = null,
    @SerialName("days_of_operation") val daysOfOperation: List<String> = emptyList(),
    @SerialName("excluded_service_dates") val excludedServiceDates: Map<String, List<String>> = emptyMap(),
    val arrivals: List<String?> = emptyList(),
)

/** Decoded polyline point in WGS84 degrees. */
@Serializable
data class MapPoint(val latitude: Double, val longitude: Double)

/** A scheduled route through the selected stop, with its remaining stops and geometry. */
@Serializable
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
fun ArrivalInfo.withTimetableDestination(
    routes: List<RouteInfo>,
    stopCode: String,
): ArrivalInfo {
    if (!isTimetabled || headsign.isNotBlank()) return this
    val route =
        routes.firstOrNull {
            it.lineName.equals(lineName, ignoreCase = true) && stopCode in it.allStopCodes
        }
    val destination = route?.destination?.takeIf { it.isNotBlank() }
    return if (destination == null) this else copy(headsign = destination)
}

/** Routes through one stop, kept together for label disambiguation. */
@Serializable
data class RouteData(val routes: List<RouteInfo>)
