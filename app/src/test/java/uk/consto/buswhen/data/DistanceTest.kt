package uk.consto.buswhen.data

import org.junit.Assert.assertTrue
import org.junit.Test
import uk.consto.buswhen.data.repository.distanceKm

class DistanceTest {
    @Test
    fun knownDistance() {
        val distance = distanceKm(51.37781, -2.35851, 51.38018, -2.36202)
        assertTrue("Expected roughly 0.4km, got $distance", distance in 0.3..0.6)
    }

    @Test
    fun samePointIsZero() {
        assertTrue(distanceKm(51.4, -2.6, 51.4, -2.6) < 0.001)
    }
}
