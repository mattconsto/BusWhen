package uk.consto.buswhen.data.api

import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import uk.consto.buswhen.data.model.BusServicesResponse
import uk.consto.buswhen.data.model.StopServicesResponse
import uk.consto.buswhen.data.model.TimetableEntryDto

/** Route/stop metadata is only exposed by this host; all live data stays on jp-api. */
interface RouteApiService {
    @GET("bus_stops")
    suspend fun getStopServices(
        @Query("atco_code") atcoCode: String,
        @Query("fields") fields: String = STOP_FIELDS,
    ): StopServicesResponse

    @GET("bus_stops")
    suspend fun getStop(
        @Query("atco_code") atcoCode: String,
        @Query("fields") fields: String = STOP_DETAIL_FIELDS,
    ): StopServicesResponse

    @GET("bus_services/")
    suspend fun getService(
        @Query("service_code") serviceCode: String,
        @Query("fields") fields: String = SERVICE_FIELDS,
    ): BusServicesResponse

    companion object {
        const val STOP_FIELDS = "atco_code,services_list,line_name_list,common_name"
        const val STOP_DETAIL_FIELDS = "atco_code,common_name,indicator,lat,lng"
        const val SERVICE_FIELDS =
            "line_name,direction,service_code,google_geom,description,dir_route_desc,stops_list_aggr,op_name"
    }
}

/** Published timetable feed, separate from live predictions. */
interface TimetableApiService {
    @GET("api/bods/timetables/stop/{atcoCode}")
    suspend fun getStopTimetable(
        @Path("atcoCode") atcoCode: String,
    ): List<TimetableEntryDto>
}
