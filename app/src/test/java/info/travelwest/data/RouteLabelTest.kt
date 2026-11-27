package info.travelwest.data

import info.travelwest.data.model.RouteInfo
import info.travelwest.data.model.StopPointEntity
import info.travelwest.ui.util.routeChipLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class RouteLabelTest {
    private fun stop(
        code: String,
        name: String,
        indicator: String? = null,
    ) = StopPointEntity(
        atcoCode = code,
        commonName = name,
        indicator = indicator,
        latitude = 51.4,
        longitude = -2.6,
    )

    private fun route(
        line: String,
        codes: List<StopPointEntity>,
        loop: Boolean = false,
        description: String? = null,
    ) = RouteInfo(
        lineName = line,
        direction = "outbound",
        serviceCode = "svc-$line",
        description = description,
        operator = null,
        allStopCodes = codes.map { it.atcoCode },
        futureStops = emptyList(),
        geometry = emptyList(),
        allStops = codes,
        isLoop = loop,
    )

    @Test
    fun uniqueLineUsesOnlyNumber() {
        val r = route("700", listOf(stop("a", "A"), stop("b", "B")))
        assertEquals("700", routeChipLabel(r, listOf(r), "a"))
    }

    @Test
    fun differentDestinationsUseTo() {
        val a = route("700", listOf(stop("s", "Sion Road"), stop("x", "Bus Station"), stop("d1", "Sion Hill")))
        val b = route("700", listOf(stop("s", "Sion Road"), stop("x", "Bus Station"), stop("d2", "Other Hill")))
        assertEquals("700 - to Sion Hill", routeChipLabel(a, listOf(a, b), "s"))
        assertEquals("700 - to Other Hill", routeChipLabel(b, listOf(a, b), "s"))
    }

    @Test
    fun descriptionDestinationIsPreferredOverFullStopName() {
        val a =
            route(
                "R2",
                listOf(stop("s", "Sladebrook Court"), stop("d1", "Roundhill Grove", "S-bound")),
                description = "Southdown - Roundhill",
            )
        val b =
            route(
                "R2",
                listOf(stop("s", "Sladebrook Court"), stop("d2", "Ralph Allen School Grounds", "W-bound")),
                description = "Roundhill - Ralph Allen School",
            )
        assertEquals("R2 - Roundhill", routeChipLabel(a, listOf(a, b), "s"))
        assertEquals("R2 - Ralph Allen School", routeChipLabel(b, listOf(a, b), "s"))
    }

    @Test
    fun sameDestinationUsesViaAfterCurrentStop() {
        val a =
            route(
                "700",
                listOf(stop("s", "Sion Road"), stop("v1", "Bus Station", "Bay 5"), stop("d", "Sion Hill")),
            )
        val b =
            route(
                "700",
                listOf(stop("s", "Sion Road"), stop("v2", "Bus Station", "Bay 6"), stop("d", "Sion Hill")),
            )
        assertEquals("700 - via Bus Station (Bay 5)", routeChipLabel(a, listOf(a, b), "s"))
        assertEquals("700 - via Bus Station (Bay 6)", routeChipLabel(b, listOf(a, b), "s"))
    }

    @Test
    fun differingOriginsUseFrom() {
        val a =
            route(
                "31",
                listOf(stop("o1", "Bus Station"), stop("s", "Lansdown Grove"), stop("d", "Lansdown Park & Ride")),
            )
        val b =
            route(
                "31",
                listOf(stop("o2", "Temple Meads"), stop("s", "Lansdown Grove"), stop("d", "Lansdown Park & Ride")),
            )
        assertEquals("31 - from Bus Station", routeChipLabel(a, listOf(a, b), "s"))
        assertEquals("31 - from Temple Meads", routeChipLabel(b, listOf(a, b), "s"))
    }

    @Test
    fun circularRoutesDoNotUseTo() {
        val a =
            route(
                "1",
                listOf(stop("o", "Bus Station"), stop("s", "Sladebrook"), stop("o", "Bus Station")),
                loop = true,
            )
        val b =
            route(
                "1",
                listOf(
                    stop("o", "Bus Station"),
                    stop("s", "Sladebrook"),
                    stop("v", "Cemetery"),
                    stop("o", "Bus Station"),
                ),
                loop = true,
            )
        assertEquals("1 - via Cemetery", routeChipLabel(b, listOf(a, b), "s"))
    }
}
