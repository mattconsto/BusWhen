package info.travelwest.data.api

import info.travelwest.data.model.BusLocation
import info.travelwest.data.model.RtiResponse
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface TravelWestService {
    /** Keyed by stop AtcoCode. */
    @GET("api/idox/rti/stops/{stopCode}")
    suspend fun getRti(
        @Path("stopCode") stopCode: String,
    ): Map<String, RtiResponse>

    /**
     * Keyed by line name, e.g. "1". Pass the vehicle IDs predicted to call at the
     * selected stop so only buses that actually serve it are returned.
     */
    @GET("api/idox/live-bus-locations/{line}")
    suspend fun getBusLocations(
        @Path("line") line: String,
        @Query("atcoCode") atcoCode: String,
        @Query("filterByVehicle") filterByVehicle: Int = 1,
        @Query("vehicles", encoded = true) vehicles: String,
        @Query("stopsAtcoCodes", encoded = true) stopsAtcoCodes: String = "",
        @Query("multipleDirections") multipleDirections: Int = 0,
    ): Map<String, List<BusLocation>>
}
