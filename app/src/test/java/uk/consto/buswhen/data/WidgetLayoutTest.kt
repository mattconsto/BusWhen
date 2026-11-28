package uk.consto.buswhen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.consto.buswhen.data.model.ArrivalInfo
import uk.consto.buswhen.widget.WidgetLayoutMath
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The widget's sizing and time rules are easy to regress when layouts are tuned. */
class WidgetLayoutTest {
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

    private fun arrival(
        cancelled: Boolean = false,
        epoch: Long? = null,
    ) = ArrivalInfo(
        lineName = "1",
        headsign = "City Centre",
        scheduledEpochMs = null,
        vehicleId = null,
        isLate = false,
        isDue = false,
        countdownMinutes = 0,
        isCancelled = cancelled,
        expectedEpochMs = epoch,
    )

    @Test
    fun onlyTinyWidgetsUseTheShortLayout() {
        assertFalse(WidgetLayoutMath.isShort(0))
        assertTrue(WidgetLayoutMath.isShort(54))
        assertTrue(WidgetLayoutMath.isShort(70))
        assertFalse(WidgetLayoutMath.isShort(71))
        assertFalse(WidgetLayoutMath.isShort(187))
    }

    @Test
    fun rowCountIsBoundedByHeightAndSlotLimit() {
        assertEquals(1, WidgetLayoutMath.rowCount(68))
        assertEquals(5, WidgetLayoutMath.rowCount(168))
        assertEquals(21, WidgetLayoutMath.rowCount(1000))
        // No reported size means never abbreviate by truncating rows.
        assertEquals(21, WidgetLayoutMath.rowCount(0))
    }

    @Test
    fun opacityMapsToOneUiBackgroundAlpha() {
        assertEquals(0, WidgetLayoutMath.backgroundAlpha(0))
        assertEquals(25, WidgetLayoutMath.backgroundAlpha(10))
        assertEquals(254, WidgetLayoutMath.backgroundAlpha(100))
        assertEquals(1, WidgetLayoutMath.backgroundAlpha(-5))
        assertEquals(254, WidgetLayoutMath.backgroundAlpha(150))
    }

    @Test
    fun lateTextStaysRedAndGetsBrighterOnDarkThemes() {
        val light = WidgetLayoutMath.lateText(false)
        val dark = WidgetLayoutMath.lateText(true)
        assertEquals(0xFF, light shr 24 and 0xFF)
        assertEquals(0xFF, dark shr 24 and 0xFF)
        assertTrue((light shr 16 and 0xFF) > (light shr 8 and 0xFF))
        assertTrue((dark shr 16 and 0xFF) > (light shr 16 and 0xFF))
    }

    @Test
    fun arrivalTimePrefersCancelledThenShowsAbsoluteTime() {
        val epoch = Instant.parse("2026-01-02T15:45:00Z").toEpochMilli()
        assertEquals("Cancelled", WidgetLayoutMath.arrivalTime(arrival(cancelled = true, epoch = epoch)))
        val expected = timeFormat.format(Instant.ofEpochMilli(epoch))
        assertEquals(expected, WidgetLayoutMath.arrivalTime(arrival(epoch = epoch)))
        assertEquals("—", WidgetLayoutMath.arrivalTime(arrival()))
    }
}
