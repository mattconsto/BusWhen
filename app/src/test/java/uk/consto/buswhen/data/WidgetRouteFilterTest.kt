package uk.consto.buswhen.data

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.consto.buswhen.widget.reconcileRouteFilter

/** A filter must never leave a widget showing no buses at all. */
class WidgetRouteFilterTest {
    private val lines = mapOf("s1" to listOf("1", "2"), "s2" to listOf("3"))

    @Test
    fun filterKeptWhenASelectedStopStillHasIt() {
        assertEquals(setOf("2"), reconcileRouteFilter(setOf("2"), listOf("s1"), lines))
    }

    @Test
    fun filterClearedWhenNoSelectedStopHasIt() {
        assertEquals(emptySet<String>(), reconcileRouteFilter(setOf("9"), listOf("s1"), lines))
    }

    @Test
    fun onlyStillAvailableEntriesSurvive() {
        assertEquals(setOf("3"), reconcileRouteFilter(setOf("2", "3"), listOf("s2"), lines))
    }

    @Test
    fun emptyFilterStaysEmpty() {
        assertEquals(emptySet<String>(), reconcileRouteFilter(emptySet(), listOf("s1"), lines))
    }
}
