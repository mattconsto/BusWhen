package uk.consto.buswhen.data

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.consto.buswhen.ui.util.abbreviatePlaceName
import uk.consto.buswhen.ui.util.fitWidgetText

class WidgetTextTest {
    @Test
    fun abbreviatesCommonSuffixes() {
        assertEquals("Nile St", abbreviatePlaceName("Nile Street"))
        assertEquals("Bus Stn", abbreviatePlaceName("Bus Station"))
        assertEquals("Sladebrook Ct", abbreviatePlaceName("Sladebrook Court"))
        assertEquals("High Grv Rd", abbreviatePlaceName("High Grove Road"))
    }

    @Test
    fun onlyWholeWordsAndLeavesOtherTextAlone() {
        assertEquals("The Weston", abbreviatePlaceName("The Weston"))
        assertEquals("Streetsville", abbreviatePlaceName("Streetsville"))
        assertEquals("St James's Pde", abbreviatePlaceName("St James's Parade"))
    }

    @Test
    fun keepsFullTextWhenItFits() {
        val fitted = fitWidgetText("Sladebrook Court", 200f) { it.length * 10f }
        assertEquals("Sladebrook Court", fitted)
    }

    @Test
    fun abbreviatesOnlyWhenTooNarrow() {
        val fitted = fitWidgetText("Sladebrook Court", 100f) { it.length * 10f }
        assertEquals("Sladebrook Ct", fitted)
    }

    @Test
    fun unknownWidthLeavesTextAlone() {
        assertEquals("Nile Street", fitWidgetText("Nile Street", 0f) { it.length * 10f })
    }
}
