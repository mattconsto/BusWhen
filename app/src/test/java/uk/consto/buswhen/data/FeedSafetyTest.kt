package uk.consto.buswhen.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import uk.consto.buswhen.data.repository.copyWithLimit
import uk.consto.buswhen.data.repository.normalizeDirection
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
