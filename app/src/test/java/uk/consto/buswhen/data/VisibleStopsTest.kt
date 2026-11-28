package uk.consto.buswhen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.consto.buswhen.data.model.StopPointEntity
import uk.consto.buswhen.data.repository.sampleVisibleStops

class VisibleStopsTest {
    private fun stop(code: String) =
        StopPointEntity(
            atcoCode = code,
            commonName = "Stop $code",
            latitude = 51.4,
            longitude = -2.6,
        )

    @Test
    fun favouritesAreAlwaysKept() {
        val favourites = listOf(stop("010FAV00001"), stop("018FAV00002"))
        val candidates = (1..50).map { stop("010${it.toString().padStart(8, '0')}") }
        val result = sampleVisibleStops(favourites, candidates, favourites.map { it.atcoCode }.toSet(), 10)
        assertTrue(result.containsAll(favourites))
        assertEquals(10, result.size)
    }

    @Test
    fun sampleIsStableAcrossRepeatedCalls() {
        val favourites = listOf(stop("010FAV00001"))
        val candidates = (1..100).map { stop("010${it.toString().padStart(8, '0')}") }
        val codes = favourites.map { it.atcoCode }.toSet()
        val first = sampleVisibleStops(favourites, candidates, codes, 12)
        val second = sampleVisibleStops(favourites, candidates, codes, 12)
        assertEquals(first, second)
    }

    @Test
    fun favouritesDoNotAppearTwice() {
        val favourite = stop("010FAV00001")
        val candidates = listOf(favourite) + (1..30).map { stop("010${it.toString().padStart(8, '0')}") }
        val result = sampleVisibleStops(listOf(favourite), candidates, setOf(favourite.atcoCode), 15)
        assertEquals(1, result.count { it.atcoCode == favourite.atcoCode })
    }

    @Test
    fun whenFavouritesFillTheLimitOnlyFavouritesAreReturned() {
        val favourites = listOf(stop("A"), stop("B"))
        val result = sampleVisibleStops(favourites, listOf(stop("C")), setOf("A", "B"), 2)
        assertEquals(favourites, result)
    }
}
