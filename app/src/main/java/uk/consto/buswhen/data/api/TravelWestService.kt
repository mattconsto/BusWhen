package uk.consto.buswhen.data.api

import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import uk.consto.buswhen.data.model.BusLocation
import uk.consto.buswhen.data.model.RtiResponse

/** Live RTI endpoint; route metadata lives on a separate host. */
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
        @Query("multipleDirections") multipleDirections: Int = 0,
    ): Map<String, List<BusLocation>>
}
