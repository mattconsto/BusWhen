package uk.consto.buswhen.data

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.consto.buswhen.data.api.decodePolyline

class PolylineDecoderTest {
    @Test
    fun decodesKnownPolyline() {
        val points = decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        assertEquals(3, points.size)
        assertEquals(38.5, points[0].latitude, 0.0001)
        assertEquals(-120.2, points[0].longitude, 0.0001)
        assertEquals(40.7, points[1].latitude, 0.0001)
        assertEquals(-120.95, points[1].longitude, 0.0001)
        assertEquals(43.252, points[2].latitude, 0.0001)
        assertEquals(-126.453, points[2].longitude, 0.0001)
    }
}
