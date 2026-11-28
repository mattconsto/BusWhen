package uk.consto.buswhen.data.api

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import uk.consto.buswhen.data.model.StopPointEntity
import java.io.InputStream

/** Feed metadata is kept so remote revisions can beat the cache. */
data class NaptanParseResult(
    val stops: List<StopPointEntity>,
    val creationDateTime: String?,
    val revisionNumber: String?,
)

private const val MAX_LATITUDE = 90.0
private const val MAX_LONGITUDE = 180.0

private val LOCALITY_TAGS = setOf("LocalityName", "Suburb", "Town")

/**
 * Streaming parser for the NaPTAN AccessNodes XML feed. Uses the platform
 * XmlPullParser so the whole 22 MB document is never held in memory at once.
 */
object NaptanParser {
    private class ParseState {
        val stops = ArrayList<StopPointEntity>()
        var creation: String? = null
        var revision: String? = null
    }

    /** Streams the large feed so it is never held in memory at once. */
    fun parse(input: InputStream): NaptanParseResult {
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(input, "UTF-8")

        val state = ParseState()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) handleStartTag(parser, state)
            event = parser.next()
        }

        return NaptanParseResult(state.stops, state.creation, state.revision)
    }

    private fun handleStartTag(
        parser: XmlPullParser,
        state: ParseState,
    ) {
        when (parser.name) {
            "NaPTAN" -> {
                state.creation = parser.getAttributeValue(null, "CreationDateTime")
                state.revision = parser.getAttributeValue(null, "RevisionNumber")
            }
            "StopPoint" -> handleStopPoint(parser, state.stops)
        }
    }

    private fun handleStopPoint(
        parser: XmlPullParser,
        stops: MutableList<StopPointEntity>,
    ) {
        val status = parser.getAttributeValue(null, "Status")
        if (status == null || status.equals("active", ignoreCase = true)) {
            parseStopPoint(parser)?.let(stops::add)
        } else {
            skipElement(parser)
        }
    }

    /** Consumes tags through the matching </StopPoint>, keeping the first text of each field. */
    private fun readStopFields(parser: XmlPullParser): Map<String, String> {
        val values = LinkedHashMap<String, String>()
        var currentTag = ""
        var depth = 0
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    depth++
                    currentTag = parser.name
                }
                XmlPullParser.TEXT -> collectText(parser.text, currentTag, values)
                XmlPullParser.END_TAG -> {
                    if (parser.name == "StopPoint" && depth <= 1) return values
                    depth--
                }
            }
            parser.next()
        }
        return values
    }

    private fun collectText(
        text: String?,
        tag: String,
        values: MutableMap<String, String>,
    ) {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isNotEmpty()) values.putIfAbsent(tag, trimmed)
    }

    /** Consumes a stop element and returns an entity only when it has valid coordinates. */
    private fun parseStopPoint(parser: XmlPullParser): StopPointEntity? {
        val values = readStopFields(parser)
        val lat = values["Latitude"]?.toDoubleOrNull()
        val lon = values["Longitude"]?.toDoubleOrNull()
        if (lat == null || lon == null) return null

        return when {
            values["AtcoCode"].isNullOrBlank() -> null
            values["CommonName"].isNullOrBlank() -> null
            lat !in -MAX_LATITUDE..MAX_LATITUDE || lon !in -MAX_LONGITUDE..MAX_LONGITUDE -> null
            else ->
                StopPointEntity(
                    atcoCode = values.getValue("AtcoCode"),
                    naptanCode = values["NaptanCode"],
                    commonName = values.getValue("CommonName"),
                    street = values["Street"],
                    indicator = values["Indicator"],
                    latitude = lat,
                    longitude = lon,
                    localityName =
                        values.entries
                            .firstOrNull { it.key in LOCALITY_TAGS }
                            ?.value,
                )
        }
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
