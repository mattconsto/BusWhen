package uk.consto.buswhen.data

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.consto.buswhen.data.model.RouteInfo
import uk.consto.buswhen.data.model.StopPointEntity
import uk.consto.buswhen.ui.util.routeChipIndices
import uk.consto.buswhen.ui.util.routeChipLabel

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
        futureStops = codes.drop(1),
        geometry = emptyList(),
        allStops = codes,
        isLoop = loop,
    )

    @Test
    fun directionInQualifierOnlyWhenStopNamesCollide() {
        val a = route("1", listOf(stop("s", "S"), stop("a", "The Avenue", "NE-bound"), stop("z", "Terminus")))
        val other = route("1", listOf(stop("s", "S"), stop("b", "Other Road"), stop("y", "Terminus")))
        assertEquals(
            "1 - via The Avenue",
            routeChipLabel(a, listOf(a, other), "s"),
        )

        val b =
            route("1", listOf(stop("s", "S"), stop("c", "The Avenue", "SW-bound"), stop("y", "Terminus")))
        assertEquals(
            "1 - via The Avenue (NE-bound)",
            routeChipLabel(a, listOf(a, b), "s"),
        )
    }

    @Test
    fun chipIndicesSortLineNumbersNumerically() {
        val eleven = route("11", listOf(stop("s", "Stop"), stop("a", "A")))
        val two = route("2", listOf(stop("s", "Stop"), stop("b", "B")))
        assertEquals(listOf(1, 0), routeChipIndices(listOf(eleven, two), "s"))
    }

    @Test
    fun hiddenRoutesDoNotQualifyVisibleChipLabels() {
        val visible = route("U3", listOf(stop("s", "Stop"), stop("a", "A")), description = "City")
        val hidden = route("U3", listOf(stop("s", "Stop")), description = "University of Bath")
        val group = listOf(visible, hidden)
        val indices = routeChipIndices(group, "s")
        val chipRoutes = indices.map { group[it] }
        assertEquals("U3", routeChipLabel(visible, chipRoutes, "s"))
    }

    @Test
    fun identicalStopsOnOneLineShareASingleChip() {
        val stops = listOf(stop("s", "Perrymead"), stop("b", "Bus Station"))
        val first = route("SKY", stops)
        val second =
            first.copy(
                serviceCode = "other-service",
                description = "Different leg",
                geometry = listOf(listOf(uk.consto.buswhen.data.model.MapPoint(51.4, -2.6))),
            )
        val otherLine = route("1", stops)
        assertEquals(listOf(2, 0), routeChipIndices(listOf(first, second, otherLine), "s"))
    }

    @Test
    fun differentStopListsOnOneLineGetSeparateChips() {
        val a = route("SKY", listOf(stop("s", "Perrymead"), stop("a", "A")))
        val b = route("SKY", listOf(stop("s", "Perrymead"), stop("b", "B")))
        val aAgain = route("SKY", listOf(stop("s", "Perrymead"), stop("a", "A")))
        assertEquals(listOf(0, 1), routeChipIndices(listOf(a, b, aAgain), "s"))
    }

    @Test
    fun terminusStopHasNoRouteChip() {
        val terminus = route("SKY", listOf(stop("s", "Perrymead")))
        val onward = route("1", listOf(stop("s", "Perrymead"), stop("b", "Bus Station")))
        assertEquals(listOf(1), routeChipIndices(listOf(terminus, onward), "s"))
    }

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
