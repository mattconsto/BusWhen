package uk.consto.buswhen.data

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.consto.buswhen.data.model.ArrivalInfo
import uk.consto.buswhen.data.model.RouteInfo
import uk.consto.buswhen.data.model.withTimetableDestination

class TimetableDestinationTest {
    private fun arrival(
        headsign: String,
        timetabled: Boolean,
    ) = ArrivalInfo(
        lineName = "R2",
        headsign = headsign,
        scheduledEpochMs = 1_000L,
        expectedEpochMs = null,
        vehicleId = null,
        isLate = false,
        isDue = false,
        countdownMinutes = 0,
        isTimetabled = timetabled,
    )

    private val route =
        RouteInfo(
            lineName = "R2",
            direction = "inbound",
            serviceCode = "40-R2-_-y10-1,in",
            description = "Southdown - Ralph Allen School",
            operator = "Abus",
            allStopCodes = listOf("0180BAC30288"),
            futureStops = emptyList(),
            geometry = emptyList(),
        )

    @Test
    fun blankTimetableHeadsignUsesRouteDestination() {
        val result = arrival("", true).withTimetableDestination(listOf(route), "0180BAC30288")
        assertEquals("Ralph Allen School", result.headsign)
    }

    @Test
    fun liveArrivalsAreNotRelabelled() {
        assertEquals("", arrival("", false).withTimetableDestination(listOf(route), "0180BAC30288").headsign)
    }

    @Test
    fun existingHeadsignIsPreserved() {
        assertEquals(
            "Southdown",
            arrival("Southdown", true).withTimetableDestination(listOf(route), "0180BAC30288").headsign,
        )
    }

    @Test
    fun unmatchedStopHasNoDestination() {
        assertEquals("", arrival("", true).withTimetableDestination(listOf(route), "OTHER").headsign)
    }
}
