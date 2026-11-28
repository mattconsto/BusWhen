package uk.consto.buswhen.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Response envelope for one stop in the RTI endpoint (keyed by AtcoCode in the JSON). */
@Serializable
data class RtiResponse(
    val rti: List<RtiItem> = emptyList(),
    val lineNotice: String? = null,
)

@Serializable
/** One live prediction; feed fields are nullable by design. */
data class RtiItem(
    val vehicleID: String? = null,
    val agencyCode: String? = null,
    val stopID: String? = null,
    val stopName: String? = null,
    val headsign: String? = null,
    val lineName: String? = null,
    val scheduledArrival: String? = null,
    val scheduledDeparture: String? = null,
    val expectedArrival: String? = null,
    val expectedDeparture: String? = null,
)

/** One live vehicle from the live-bus-locations endpoint (keyed by line in the JSON). */
@Serializable
data class BusLocation(
    val vehicleID: String? = null,
    val latitude: String? = null,
    val longitude: String? = null,
    val lastUpdated: String? = null,
    @SerialName("destinationAtcoCode") val destinationAtcoCode: String? = null,
    @SerialName("originAtcoCode") val originAtcoCode: String? = null,
)
