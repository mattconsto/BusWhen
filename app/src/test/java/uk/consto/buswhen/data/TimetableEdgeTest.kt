package uk.consto.buswhen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.consto.buswhen.AppConstants
import uk.consto.buswhen.data.api.isExcludedServiceDate
import uk.consto.buswhen.data.api.timetableEpoch
import java.time.LocalDate
import java.time.ZoneId

/** Bank holidays, DST gaps and a device zone outside the UK. */
class TimetableEdgeTest {
    @Test
    fun recurringAndSpecificExclusionsAreHonoured() {
        val excluded =
            mapOf(
                "Christmas Day" to listOf("25-12"),
                "Good Friday" to listOf("2026-04-03"),
            )
        assertTrue(isExcludedServiceDate(LocalDate.of(2026, 12, 25), excluded))
        assertTrue(isExcludedServiceDate(LocalDate.of(2026, 4, 3), excluded))
        assertEquals(false, isExcludedServiceDate(LocalDate.of(2026, 4, 4), excluded))
    }

    @Test
    fun springForwardGapIsNotInventedAsADeparture() {
        val springForward = LocalDate.of(2026, 3, 29)
        assertNull(timetableEpoch("01:30", springForward))
        assertNotNull(timetableEpoch("03:30", springForward))
    }

    @Test
    fun timetableTimesUseUkZoneNotTheDeviceZone() {
        assertEquals("Europe/London", AppConstants.TIMETABLE_ZONE.id)
        val date = LocalDate.of(2026, 11, 28)
        val uk = timetableEpoch("09:00", date)
        val us = timetableEpoch("09:00", date, ZoneId.of("America/New_York"))
        assertNotNull(uk)
        assertTrue(uk != us)
    }
}
