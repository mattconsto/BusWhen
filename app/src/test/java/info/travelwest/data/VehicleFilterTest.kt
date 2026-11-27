package info.travelwest.data

import info.travelwest.data.model.ArrivalInfo
import info.travelwest.data.model.vehiclesByLine
import org.junit.Assert.assertEquals
import org.junit.Test

class VehicleFilterTest {
    private fun arrival(
        line: String,
        vehicle: String?,
    ) = ArrivalInfo(
        lineName = line,
        headsign = "Test",
        scheduledEpochMs = null,
        expectedEpochMs = null,
        vehicleId = vehicle,
        isLate = false,
        isDue = false,
        countdownMinutes = 0,
    )

    @Test
    fun groupsVehicleIdsPerLineAndDeduplicates() {
        val arrivals =
            listOf(
                arrival("1", "FB-30201"),
                arrival("1", "FB-43007"),
                // duplicate
                arrival("1", "FB-30201"),
                arrival("39", "FB-30175"),
            )
        val result = vehiclesByLine(arrivals)
        assertEquals(setOf("1", "39"), result.keys)
        assertEquals(listOf("FB-30201", "FB-43007"), result["1"])
        assertEquals(listOf("FB-30175"), result["39"])
    }

    @Test
    fun ignoresArrivalsWithoutVehicleIdOrLine() {
        val arrivals =
            listOf(
                arrival("1", "FB-30201"),
                // schedule-only, no live vehicle
                arrival("A4", null),
                // missing line
                arrival("", "FB-99999"),
            )
        val result = vehiclesByLine(arrivals)
        assertEquals(mapOf("1" to listOf("FB-30201")), result)
    }
}
