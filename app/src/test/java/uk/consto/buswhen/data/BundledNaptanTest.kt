package uk.consto.buswhen.data

import org.junit.Assert.assertTrue
import org.junit.Test
import uk.consto.buswhen.data.api.NaptanParser
import java.io.File
import java.util.zip.GZIPInputStream

/** Verifies the bundled NaPTAN asset is present, compressed and parseable. */
class BundledNaptanTest {
    @Test
    fun bundledFeedContainsStops() {
        // Source asset is gzipped; AGP decompresses it to naptan.xml inside the APK.
        val asset = File("src/main/assets/naptan.xml.gz")
        assertTrue("Missing bundled NaPTAN asset: ${asset.absolutePath}", asset.exists())

        val result = GZIPInputStream(asset.inputStream()).use { NaptanParser.parse(it) }
        assertTrue("Expected parsed stops, got ${result.stops.size}", result.stops.size > 1000)
        assertTrue(
            "Expected Bath/Bristol area stops",
            result.stops.any { it.atcoCode.startsWith("018") },
        )
        assertTrue(
            "Final stop of route 1 should be imported",
            result.stops.any { it.atcoCode == "0180BAC01277" },
        )
    }
}
