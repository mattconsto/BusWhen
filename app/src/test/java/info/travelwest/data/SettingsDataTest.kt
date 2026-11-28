package info.travelwest.data

import info.travelwest.AppConstants
import info.travelwest.data.local.AppColorTheme
import info.travelwest.data.local.NaptanInterval
import info.travelwest.data.model.AtcoAreas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure settings and reference data: no Android context or DataStore needed. */
class SettingsDataTest {
    @Test
    fun themeKeysResolveAndFallBack() {
        assertEquals(AppColorTheme.FOREST, AppColorTheme.fromKey("forest"))
        assertEquals(AppColorTheme.VIOLET, AppColorTheme.fromKey("violet"))
        assertEquals(AppColorTheme.TRAVELWEST, AppColorTheme.fromKey("missing"))
        assertEquals(AppColorTheme.TRAVELWEST, AppColorTheme.fromKey(null))
    }

    @Test
    fun themeKeysAndColoursAreDistinct() {
        assertEquals(
            AppColorTheme.entries.size,
            AppColorTheme.entries.map { it.key }.distinct().size,
        )
        assertEquals(
            AppColorTheme.entries.size,
            AppColorTheme.entries.map { it.palette }.distinct().size,
        )
    }

    @Test
    fun intervalKeysResolveAndFallBack() {
        assertEquals(NaptanInterval.DAILY, NaptanInterval.fromKey("daily"))
        assertEquals(NaptanInterval.MONTHLY, NaptanInterval.fromKey("missing"))
        assertEquals(NaptanInterval.MONTHLY, NaptanInterval.fromKey(null))
        assertEquals(0L, NaptanInterval.NEVER.days)
    }

    @Test
    fun atcoAreaCodesAreUniqueAndGrouped() {
        val areas = AtcoAreas.all
        assertTrue("Expected the full NaPTAN area list", areas.size > 100)
        assertEquals(areas.size, areas.map { it.code }.distinct().size)
        assertTrue(areas.any { it.code == "010" && it.name == "Bristol" })
        assertTrue(areas.any { it.code == "018" && it.region == "South West" })
    }

    @Test
    fun mapZoomBoundsContainEveryPresetZoom() {
        val presets =
            listOf(
                AppConstants.DEFAULT_ZOOM,
                AppConstants.DETAIL_MAP_ZOOM,
                AppConstants.LOCATION_ZOOM,
            )
        assertTrue(AppConstants.MIN_MAP_ZOOM < AppConstants.MAX_MAP_ZOOM)
        presets.forEach { zoom ->
            assertTrue(zoom in AppConstants.MIN_MAP_ZOOM..AppConstants.MAX_MAP_ZOOM)
        }
    }

    @Test
    fun naptanUrlKeepsTheAreaCodesAsTheLastParameter() {
        val url = AppConstants.naptanUrl(listOf("010", "018"))
        assertEquals(
            "https://naptan.api.dft.gov.uk/v1/access-nodes?dataFormat=xml&atcoAreaCodes=010,018",
            url,
        )
        assertTrue(url.contains("dataFormat=xml"))
    }
}
