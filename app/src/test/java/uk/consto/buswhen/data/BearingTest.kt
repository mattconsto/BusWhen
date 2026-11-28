package uk.consto.buswhen.data

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.consto.buswhen.data.repository.bearingDegrees

class BearingTest {
    @Test
    fun northIsZeroDegrees() {
        assertEquals(0.0, bearingDegrees(51.0, -2.0, 51.01, -2.0), 0.01)
    }

    @Test
    fun eastIsNinetyDegrees() {
        assertEquals(90.0, bearingDegrees(51.0, -2.0, 51.0, -1.99), 0.5)
    }

    @Test
    fun southIsOneEightyDegrees() {
        assertEquals(180.0, bearingDegrees(51.0, -2.0, 50.99, -2.0), 0.01)
    }

    @Test
    fun westIsTwoSeventyDegrees() {
        assertEquals(270.0, bearingDegrees(51.0, -2.0, 51.0, -2.01), 0.5)
    }
}
