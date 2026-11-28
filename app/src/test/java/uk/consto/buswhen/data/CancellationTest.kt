package uk.consto.buswhen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.consto.buswhen.data.model.ArrivalEntity
import uk.consto.buswhen.data.repository.arrivalKey
import uk.consto.buswhen.data.repository.mergeArrivalsAfterRefresh

class CancellationTest {
    private val now = 1_000_000L

    private fun arrival(
        line: String = "1",
        stopName: String = "The Weston",
        scheduled: Long = now + 10 * 60_000L,
        cancelled: Boolean = false,
    ) = ArrivalEntity(
        stopCode = "0180BAC30359",
        lineName = line,
        headsign = "City Centre",
        scheduledEpochMs = scheduled,
        expectedEpochMs = null,
        vehicleId = "FB-1",
        fetchedAt = now,
        stopName = stopName,
        cancelled = cancelled,
    )

    @Test
    fun vanishedArrivalIsCarriedForwardAsCancelled() {
        val previous = listOf(arrival())
        val result = mergeArrivalsAfterRefresh(previous, emptyList(), now)
        assertEquals(1, result.size)
        assertTrue(result.first().cancelled)
        assertEquals(arrivalKey(previous.first()), arrivalKey(result.first()))
    }

    @Test
    fun cancelledArrivalPersistsAcrossRefreshes() {
        val cancelled = arrival(cancelled = true)
        val result = mergeArrivalsAfterRefresh(listOf(cancelled), emptyList(), now + 60_000L)
        assertEquals(1, result.size)
        assertTrue(result.first().cancelled)
    }

    @Test
    fun cancelledArrivalIsClearedWhenItReappears() {
        val cancelled = arrival(cancelled = true)
        val live = arrival()
        val result = mergeArrivalsAfterRefresh(listOf(cancelled), listOf(live), now)
        assertEquals(1, result.size)
        assertFalse(result.first().cancelled)
    }

    @Test
    fun cancelledArrivalIsDroppedOnceScheduledTimePasses() {
        val past = arrival(scheduled = now - 1_000L, cancelled = true)
        assertTrue(mergeArrivalsAfterRefresh(listOf(past), emptyList(), now).isEmpty())
    }

    @Test
    fun keyIncludesLineStopNameAndSchedule() {
        val a = arrival(line = "1", stopName = "A")
        val b = arrival(line = "2", stopName = "A")
        val c = arrival(line = "1", stopName = "B")
        val d = arrival(line = "1", stopName = "A", scheduled = now + 20 * 60_000L)
        val keys = setOf(arrivalKey(a), arrivalKey(b), arrivalKey(c), arrivalKey(d))
        assertEquals(4, keys.size)
    }
}
