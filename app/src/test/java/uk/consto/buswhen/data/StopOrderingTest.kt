package uk.consto.buswhen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.consto.buswhen.data.model.StopPointEntity
import uk.consto.buswhen.data.model.stopFamilyName
import uk.consto.buswhen.ui.util.naturalCompare
import uk.consto.buswhen.ui.util.naturalStopOrder

class StopOrderingTest {
    private fun stop(
        code: String,
        name: String,
        indicator: String? = null,
    ) = StopPointEntity(
        atcoCode = code,
        commonName = name,
        indicator = indicator,
        latitude = 51.4,
        longitude = -2.5,
    )

    @Test
    fun bayNumbersSortNumerically() {
        val names = listOf("Bus Station Bay 10", "Bus Station Bay 2", "Bus Station Bay 1")
        assertEquals(
            listOf("Bus Station Bay 1", "Bus Station Bay 2", "Bus Station Bay 10"),
            names.sortedWith { a, b -> naturalCompare(a, b) },
        )
    }

    @Test
    fun stopsSortByIndicatorThenName() {
        val stops =
            listOf(
                stop("C", "Bus Station", "Bay 10"),
                stop("A", "Bus Station", "Bay 2"),
                stop("B", "Bus Station", "Bay 1"),
            )
        assertEquals(listOf("B", "A", "C"), stops.sortedWith(naturalStopOrder).map { it.atcoCode })
    }

    @Test
    fun bayAndDirectionVariantsShareAFamily() {
        val base = stop("A", "Bus Station", "Bay 1")
        assertEquals(stopFamilyName(base), stopFamilyName(stop("B", "Bus Station", "Bay 10")))
        assertEquals(stopFamilyName(base), stopFamilyName(stop("C", "Bus Station Bay 2")))
        assertEquals(
            stopFamilyName(stop("D", "High Street", "Northbound")),
            stopFamilyName(stop("E", "High Street Southbound")),
        )
    }

    @Test
    fun unrelatedStopsDoNotShareAFamily() {
        assertTrue(stopFamilyName(stop("A", "Bus Station")) != stopFamilyName(stop("B", "Rail Station")))
    }
}
