package info.travelwest.data

import info.travelwest.data.repository.copyWithLimit
import info.travelwest.data.repository.normalizeDirection
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Small helpers that protect the feed import from bad data. */
class FeedSafetyTest {
    @Test
    fun directionAliasesMatchTheServiceApi() {
        assertEquals("inbound", normalizeDirection(" in "))
        assertEquals("outbound", normalizeDirection("OUT"))
        assertEquals("inbound", normalizeDirection("Inbound"))
        assertEquals("westbound", normalizeDirection("Westbound"))
    }

    @Test
    fun copyWithLimitCopiesAllBytesWhenWithinBudget() {
        val input = ByteArrayInputStream("hello world".toByteArray())
        val output = ByteArrayOutputStream()
        copyWithLimit(input, output, maxBytes = 100)
        assertArrayEquals("hello world".toByteArray(), output.toByteArray())
    }

    @Test
    fun copyWithLimitRejectsOversizedFeed() {
        val input = ByteArrayInputStream(ByteArray(64) { 1 })
        val output = ByteArrayOutputStream()
        assertThrows(IllegalStateException::class.java) {
            copyWithLimit(input, output, maxBytes = 32)
        }
    }
}
