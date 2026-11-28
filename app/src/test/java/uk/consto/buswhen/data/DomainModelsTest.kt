package uk.consto.buswhen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.consto.buswhen.data.model.ArrivalEntity
import uk.consto.buswhen.data.model.ArrivalInfo
import uk.consto.buswhen.data.model.latestLiveEpochByLine
import uk.consto.buswhen.data.model.liveServiceDates
import uk.consto.buswhen.data.model.occursOn
import uk.consto.buswhen.data.model.toInfo
import uk.consto.buswhen.data.model.withNow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class DomainModelsTest {
    private val scheduled = 1_000_000L
    private val now = 970_000L // 30 s before schedule

    @Test
    fun countdownAdvancesWithTheClockWithoutNewFeedData() {
        val target = 3_600_000L
        val info =
            ArrivalInfo(
                lineName = "1",
                headsign = "City",
                scheduledEpochMs = target,
                expectedEpochMs = target,
                vehicleId = "V",
                isLate = false,
                isDue = false,
                countdownMinutes = 60,
            )
        val later = info.withNow(target - 120_000L)
        assertEquals(2, later.countdownMinutes)
        assertEquals("2 min", later.countdownText)
        assertEquals(info.scheduledEpochMs, later.scheduledEpochMs)
        assertEquals(info.expectedEpochMs, later.expectedEpochMs)

        val imminent = info.withNow(target - 30_000L)
        assertTrue(imminent.isDue)
        assertEquals("Due", imminent.countdownText)
    }

    @Test
    fun onTimeBusIsNotLate() {
        val entity =
            ArrivalEntity(
                stopCode = "S",
                lineName = "39",
                headsign = "Bristol",
                scheduledEpochMs = scheduled,
                expectedEpochMs = scheduled + 5_000L,
                vehicleId = "V",
                fetchedAt = now,
            )
        val info = entity.toInfo(now)
        assertFalse(info.isLate)
        assertTrue(info.isDue)
        assertEquals(0, info.countdownMinutes)
    }

    @Test
    fun busMoreThanOneMinuteLateIsFlagged() {
        val entity =
            ArrivalEntity(
                stopCode = "S",
                lineName = "U3",
                headsign = "Bath",
                scheduledEpochMs = scheduled,
                expectedEpochMs = scheduled + 125_000L,
                vehicleId = "V",
                fetchedAt = now,
            )
        val info = entity.toInfo(now)
        assertTrue(info.isLate)
    }

    @Test
    fun expectedTimeFallsBackToScheduleForCountdown() {
        val entity =
            ArrivalEntity(
                stopCode = "S",
                lineName = "A4",
                headsign = "Airport",
                scheduledEpochMs = scheduled,
                expectedEpochMs = null,
                vehicleId = null,
                fetchedAt = now,
            )
        val info = entity.toInfo(now)
        assertFalse(info.isLate)
        assertTrue(info.isDue)
        assertEquals(0, info.countdownMinutes)
    }

    @Test
    fun noTimestampsProducesSafeCountdown() {
        val entity =
            ArrivalEntity(
                stopCode = "S",
                lineName = "U1",
                headsign = "City Centre",
                scheduledEpochMs = null,
                expectedEpochMs = null,
                vehicleId = "V",
                fetchedAt = now,
            )
        val info = entity.toInfo(now)
        assertEquals(false, info.hasTime)
        assertEquals("—", info.countdownText)
        assertEquals(0, info.countdownMinutes)
    }

    @Test
    fun countdownShowsMinutesUntilFortyFiveThenAbsoluteTime() {
        val formatter = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
        val withinLimit =
            ArrivalEntity(
                stopCode = "S",
                lineName = "1",
                headsign = "Test",
                scheduledEpochMs = now + 45 * 60_000L,
                expectedEpochMs = null,
                vehicleId = "V",
                fetchedAt = now,
            ).toInfo(now)
        assertEquals("45 min", withinLimit.countdownText)

        val beyondLimit =
            ArrivalEntity(
                stopCode = "S",
                lineName = "1",
                headsign = "Test",
                scheduledEpochMs = now + 46 * 60_000L,
                expectedEpochMs = null,
                vehicleId = "V",
                fetchedAt = now,
            ).toInfo(now)
        assertEquals(formatter.format(Instant.ofEpochMilli(now + 46 * 60_000L)), beyondLimit.countdownText)
    }

    @Test
    fun nearArrivalIsDue() {
        val entity =
            ArrivalEntity(
                stopCode = "S",
                lineName = "39",
                headsign = "Bristol",
                scheduledEpochMs = now + 20_000L,
                expectedEpochMs = now + 20_000L,
                vehicleId = "V",
                fetchedAt = now,
            )
        val info = entity.toInfo(now)
        assertTrue(info.isDue)
        assertEquals(0, info.countdownMinutes)
    }

    @Test
    fun arrivalsAreShownOnTheDateOfTheirActualTime() {
        val zone = java.time.ZoneId.of("Europe/London")
        val today = java.time.LocalDate.of(2026, 11, 28)
        val afterMidnight = today.plusDays(1).atTime(0, 9).atZone(zone).toInstant().toEpochMilli()
        val arrival =
            ArrivalInfo(
                lineName = "U3",
                headsign = "",
                scheduledEpochMs = afterMidnight,
                expectedEpochMs = null,
                vehicleId = "V",
                isLate = false,
                isDue = false,
                countdownMinutes = 0,
            )
        assertEquals(false, arrival.occursOn(today))
        assertEquals(true, arrival.occursOn(today.plusDays(1)))
    }

    @Test
    fun liveDatesAttributeJustAfterMidnightToTheRightDay() {
        val zone = java.time.ZoneId.systemDefault()
        val today = java.time.LocalDate.of(2026, 11, 28)
        val justAfterMidnight = today.atTime(0, 9).atZone(zone).toInstant().toEpochMilli()
        val lateTonight = today.minusDays(1).atTime(23, 50).atZone(zone).toInstant().toEpochMilli()

        fun arrival(
            epoch: Long,
            timetabled: Boolean = false,
        ) = ArrivalInfo(
            lineName = "1",
            headsign = "",
            scheduledEpochMs = epoch,
            expectedEpochMs = null,
            vehicleId = null,
            isLate = false,
            isDue = false,
            countdownMinutes = 0,
            isTimetabled = timetabled,
        )
        assertEquals(
            setOf(today, today.minusDays(1)),
            liveServiceDates(
                listOf(arrival(justAfterMidnight), arrival(lateTonight), arrival(justAfterMidnight, true)),
            ),
        )
    }

    @Test
    fun latestLiveEpochByLineIgnoresTimetableRows() {
        fun arrival(
            epoch: Long,
            timetabled: Boolean,
            line: String = "1",
        ) = ArrivalInfo(
            lineName = line,
            headsign = "",
            scheduledEpochMs = epoch,
            expectedEpochMs = null,
            vehicleId = null,
            isLate = false,
            isDue = false,
            countdownMinutes = 0,
            isTimetabled = timetabled,
        )
        assertEquals(
            mapOf("1" to 1_000L, "2" to 2_000L),
            latestLiveEpochByLine(
                listOf(
                    arrival(1_000L, false),
                    arrival(9_000L, true),
                    arrival(2_000L, false, "2"),
                ),
            ),
        )
    }

    @Test
    fun timetabledArrivalWithoutHeadsignIsLabelled() {
        val info =
            ArrivalInfo(
                lineName = "R2",
                headsign = "",
                scheduledEpochMs = now + 60_000L,
                expectedEpochMs = null,
                vehicleId = null,
                isLate = false,
                isDue = false,
                countdownMinutes = 1,
                isTimetabled = true,
            )
        assertTrue(info.widgetLabel.contains("Timetabled"))
        assertTrue(info.displayHeadsign.contains("Timetabled"))
    }
}
