package uk.consto.buswhen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uk.consto.buswhen.data.model.TimetableEntryDto
import uk.consto.buswhen.data.repository.DayDirection
import uk.consto.buswhen.data.repository.adjacentServiceDate
import java.time.LocalDate

/** Day links skip dates with no service, using cached timetable and live dates. */
class DayLinksTest {
    private val monday = LocalDate.of(2026, 11, 30)
    private val entries =
        listOf(
            TimetableEntryDto(
                service = "1",
                daysOfOperation = listOf("Monday"),
                arrivals = listOf("09:00"),
            ),
        )

    @Test
    fun nextSkipsEmptyWeekdaysToTimetableService() {
        val from = monday.minusDays(1) // Sunday
        assertEquals(monday, adjacentServiceDate(from, DayDirection.NEXT, emptySet(), entries))
    }

    @Test
    fun previousSkipsEmptyDaysToTimetableService() {
        val from = monday.plusDays(2) // Wednesday
        assertEquals(monday, adjacentServiceDate(from, DayDirection.PREVIOUS, emptySet(), entries))
    }

    @Test
    fun aLiveOnlyDateCountsAsService() {
        val live = monday.plusDays(1)
        assertEquals(live, adjacentServiceDate(monday, DayDirection.NEXT, setOf(live), entries))
        assertEquals(
            live,
            adjacentServiceDate(monday.plusDays(2), DayDirection.PREVIOUS, setOf(live), entries),
        )
    }

    @Test
    fun excludedBankHolidayIsSkipped() {
        val christmas = LocalDate.of(2026, 12, 25)
        val entry =
            TimetableEntryDto(
                service = "1",
                daysOfOperation = listOf("Friday"),
                excludedServiceDates = mapOf("Christmas Day" to listOf("25-12")),
                arrivals = listOf("09:00"),
            )
        assertNull(
            adjacentServiceDate(
                christmas.minusDays(1),
                DayDirection.NEXT,
                emptySet(),
                listOf(entry),
                maxDays = 1,
            ),
        )
    }

    @Test
    fun noServiceWithinWindowReturnsNull() {
        assertNull(
            adjacentServiceDate(
                monday.plusDays(2),
                DayDirection.NEXT,
                emptySet(),
                entries,
                maxDays = 4,
            ),
        )
    }
}
