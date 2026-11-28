package uk.consto.buswhen.data

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.consto.buswhen.data.model.ArrivalInfo
import uk.consto.buswhen.data.repository.mergeTimetabledArrivals

class TimetabledMergeTest {
    private fun arrival(
        line: String,
        time: Long,
        timetabled: Boolean = false,
    ) = ArrivalInfo(
        lineName = line,
        headsign = "",
        scheduledEpochMs = time,
        expectedEpochMs = null,
        vehicleId = null,
        isLate = false,
        isDue = false,
        countdownMinutes = 0,
        isTimetabled = timetabled,
    )

    @Test
    fun aRouteWithoutLiveBusesKeepsItsTimetabledRows() {
        val live = listOf(arrival("1", 100_000L), arrival("1", 200_000L))
        val timetabled =
            listOf(
                arrival("1", 150_000L, true),
                arrival("2", 180_000L, true),
            )
        val merged = mergeTimetabledArrivals(live, timetabled)
        assertEquals(listOf(100_000L, 180_000L, 200_000L), merged.map { it.scheduledEpochMs })
    }

    @Test
    fun timetabledRowsFollowTheLastLiveBus() {
        val live = listOf(arrival("1", 100_000L), arrival("1", 200_000L))
        val timetabled =
            listOf(
                // duplicates a live bus window
                arrival("1", 150_000L, true),
                arrival("1", 350_000L, true),
                arrival("39", 400_000L, true),
            )
        val merged = mergeTimetabledArrivals(live, timetabled)
        assertEquals(listOf(100_000L, 200_000L, 350_000L, 400_000L), merged.map { it.scheduledEpochMs })
        assertEquals(false, merged[0].isTimetabled)
        assertEquals(true, merged[2].isTimetabled)
    }

    @Test
    fun delayedBusIsOrderedByPredictedArrival() {
        val delayed = arrival("1", 100_000L).copy(expectedEpochMs = 400_000L)
        val onTime = arrival("2", 200_000L)
        val merged = mergeTimetabledArrivals(listOf(delayed, onTime), emptyList())
        assertEquals(listOf("2", "1"), merged.map { it.lineName })
    }

    @Test
    fun withNoLiveBusesAllTimetabledRowsAreShown() {
        val timetabled = listOf(arrival("X", 100L, true), arrival("X", 200L, true))
        assertEquals(2, mergeTimetabledArrivals(emptyList(), timetabled).size)
    }
}
