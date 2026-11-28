package uk.consto.buswhen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.consto.buswhen.data.api.NaptanParser
import java.io.ByteArrayInputStream

class NaptanParserTest {
    private val sample =
        """
        <?xml version="1.0" encoding="utf-8"?>
        <NaPTAN xmlns="http://www.naptan.org.uk/" CreationDateTime="2026-01-01T00:00:00" RevisionNumber="7">
          <StopPoints>
            <StopPoint Status="active">
              <AtcoCode>0100AAA00001</AtcoCode>
              <NaptanCode>abc123</NaptanCode>
              <Descriptor>
                <CommonName xml:lang="en">Test Stop</CommonName>
                <Street xml:lang="en">Main Street</Street>
                <Indicator xml:lang="en">Stop A</Indicator>
              </Descriptor>
              <Place>
                <LocalityName>Test Town</LocalityName>
                <Location>
                  <Latitude>51.5</Latitude>
                  <Longitude>-2.6</Longitude>
                </Location>
              </Place>
            </StopPoint>
            <StopPoint Status="inactive">
              <AtcoCode>0100AAA00002</AtcoCode>
              <Descriptor><CommonName>Inactive Stop</CommonName></Descriptor>
              <Place><Location><Latitude>51.5</Latitude><Longitude>-2.6</Longitude></Location></Place>
            </StopPoint>
            <StopPoint Status="active">
              <AtcoCode>0100AAA00003</AtcoCode>
              <Descriptor><CommonName>Bad Coordinates</CommonName></Descriptor>
              <Place><Location><Latitude>nope</Latitude><Longitude>-2.6</Longitude></Location></Place>
            </StopPoint>
          </StopPoints>
        </NaPTAN>
        """.trimIndent()

    @Test
    fun parsesActiveStopWithFields() {
        val result = NaptanParser.parse(ByteArrayInputStream(sample.toByteArray()))
        assertEquals("7", result.revisionNumber)
        assertEquals("2026-01-01T00:00:00", result.creationDateTime)
        assertEquals(1, result.stops.size)
        val stop = result.stops.first()
        assertEquals("0100AAA00001", stop.atcoCode)
        assertEquals("Test Stop", stop.commonName)
        assertEquals("Main Street", stop.street)
        assertEquals("Stop A", stop.indicator)
        assertEquals(51.5, stop.latitude, 0.0001)
        assertEquals(-2.6, stop.longitude, 0.0001)
    }

    @Test
    fun skipsInactiveAndInvalidStops() {
        val result = NaptanParser.parse(ByteArrayInputStream(sample.toByteArray()))
        assertTrue(result.stops.none { it.atcoCode == "0100AAA00002" })
        assertTrue(result.stops.none { it.atcoCode == "0100AAA00003" })
    }
}
