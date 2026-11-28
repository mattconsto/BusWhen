package uk.consto.buswhen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uk.consto.buswhen.data.api.formatRelativeTime
import uk.consto.buswhen.data.api.parseFirstIsoTime
import uk.consto.buswhen.data.api.parseIsoTime
import java.time.Instant

class TimeSupportTest {
    @Test
    fun parsesIsoTimestamp() {
        val expected = Instant.parse("2026-11-21T02:44:00Z").toEpochMilli()
        assertEquals(expected, parseIsoTime("2026-11-21T02:44:00Z"))
    }

    @Test
    fun rejectsInvalidTimestamp() {
        assertNull(parseIsoTime("not-a-time"))
        assertNull(parseIsoTime(null))
    }

    @Test
    fun fallsBackToArrivalWhenDepartureIsBlank() {
        val arrival = "2026-11-22T17:22:00Z"
        val expected = Instant.parse(arrival).toEpochMilli()
        // Terminating buses have a scheduledArrival but no scheduledDeparture.
        assertEquals(expected, parseFirstIsoTime(arrival, ""))
        assertEquals(expected, parseFirstIsoTime(null, "", arrival))
        assertEquals(null, parseFirstIsoTime("", null))
    }

    @Test
    fun formatsRelativeTime() {
        val now = 1_000_000L
        assertEquals("just now", formatRelativeTime(now, now))
        assertEquals("2 min ago", formatRelativeTime(now - 120_000L, now))
        assertEquals("1 h ago", formatRelativeTime(now - 3_600_000L, now))
        assertEquals("—", formatRelativeTime(null, now))
    }
}
