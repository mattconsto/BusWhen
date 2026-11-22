package info.travelwest.data.api

import info.travelwest.data.model.StopPointEntity
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream

data class NaptanParseResult(
    val stops: List<StopPointEntity>,
    val creationDateTime: String?,
    val revisionNumber: String?,
)

/**
 * Streaming parser for the NaPTAN AccessNodes XML feed. Uses the platform
 * XmlPullParser so the whole 22 MB document is never held in memory at once.
 */
object NaptanParser {

    fun parse(input: InputStream): NaptanParseResult {
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(input, "UTF-8")

        val stops = ArrayList<StopPointEntity>()
        var creation: String? = null
        var revision: String? = null

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "NaPTAN" -> {
                        creation = parser.getAttributeValue(null, "CreationDateTime")
                        revision = parser.getAttributeValue(null, "RevisionNumber")
                    }
                    "StopPoint" -> {
                        val status = parser.getAttributeValue(null, "Status")
                        if (status == null || status.equals("active", ignoreCase = true)) {
                            parseStopPoint(parser)?.let(stops::add)
                        } else {
                            skipElement(parser)
                        }
                    }
                }
            }
            event = parser.next()
        }

        return NaptanParseResult(stops, creation, revision)
    }

    /** Consumes tags through the matching </StopPoint> and returns a stop if it has valid coordinates. */
    private fun parseStopPoint(parser: XmlPullParser): StopPointEntity? {
        var atcoCode = ""
        var naptanCode: String? = null
        var commonName = ""
        var street: String? = null
        var indicator: String? = null
        var locality: String? = null
        var latitude: String? = null
        var longitude: String? = null
        var currentTag = ""
        var depth = 0

        while (true) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    depth++
                    currentTag = parser.name
                }
                XmlPullParser.TEXT -> {
                    val text = parser.text?.trim().takeUnless { it.isNullOrBlank() } ?: ""
                    if (text.isNotEmpty()) {
                        when (currentTag) {
                            "AtcoCode" -> if (atcoCode.isEmpty()) atcoCode = text
                            "NaptanCode" -> if (naptanCode == null) naptanCode = text
                            "CommonName" -> if (commonName.isEmpty()) commonName = text
                            "Street" -> if (street == null) street = text
                            "Indicator" -> if (indicator == null) indicator = text
                            "LocalityName", "Suburb", "Town" -> if (locality == null) locality = text
                            "Latitude" -> if (latitude == null) latitude = text
                            "Longitude" -> if (longitude == null) longitude = text
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "StopPoint" && depth <= 1) break
                    depth--
                }
                XmlPullParser.END_DOCUMENT -> break
            }
            parser.next()
        }

        val lat = latitude?.toDoubleOrNull() ?: return null
        val lon = longitude?.toDoubleOrNull() ?: return null
        if (atcoCode.isBlank() || commonName.isBlank()) return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null

        return StopPointEntity(
            atcoCode = atcoCode,
            naptanCode = naptanCode,
            commonName = commonName,
            street = street,
            indicator = indicator,
            latitude = lat,
            longitude = lon,
            localityName = locality,
        )
    }

    private fun skipElement(parser: XmlPullParser) {
        var depth = 0
        while (true) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> {
                    depth--
                    if (depth <= 0) return
                }
                XmlPullParser.END_DOCUMENT -> return
            }
            parser.next()
        }
    }
}
