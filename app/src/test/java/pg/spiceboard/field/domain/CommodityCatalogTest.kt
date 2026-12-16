package pg.spiceboard.field.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommodityCatalogTest {
    private val defaults = CommodityCatalog.effective(null)

    @Test fun defaultsCoverTheElevenStatutoryCategoriesInTheirGroups() {
        val groups = CommodityCatalog.byCategory(defaults)
        assertEquals(setOf("VANILLA", "CARDAMOM", "NUTMEG", "ANNATTO"), groups[CommodityCategory.POD_SEED]!!.toSet())
        assertEquals(setOf("GINGER", "TURMERIC", "CINNAMON"), groups[CommodityCategory.ROOT_BARK]!!.toSet())
        assertEquals(setOf("PEPPER", "CLOVES", "MINT", "CHILLI"), groups[CommodityCategory.FRUIT_BUD_LEAF]!!.toSet())
        assertEquals(11, groups.values.sumOf { it.size })
        assertFalse(CommodityCatalog.regulated(defaults, Commodity.OTHER))
    }

    @Test fun everyDefaultHasAnEnumCodeAndViceVersa() {
        assertEquals(Commodity.entries.map { it.name }.toSet(), defaults.map { it.code }.toSet())
    }

    @Test fun onlyVanillaUsesBeanGrading() {
        val vanillaGraded = Commodity.entries.filter { CommodityCatalog.grading(defaults, it) == GradingScheme.VANILLA }
        assertEquals(listOf(Commodity.VANILLA), vanillaGraded)
    }

    @Test fun serverListReplacesDefaultsAndOrdersPickers() {
        val server = listOf(
            CommoditySpec("CLOVES", CommodityCategory.FRUIT_BUD_LEAF, sortOrder = 5),
            CommoditySpec("VANILLA", CommodityCategory.POD_SEED, grading = GradingScheme.VANILLA, sortOrder = 10),
            CommoditySpec("MINT", CommodityCategory.FRUIT_BUD_LEAF, active = false, sortOrder = 1),
            // A spice this app version has no code for is carried but not offered.
            CommoditySpec("LEMONGRASS", CommodityCategory.FRUIT_BUD_LEAF, sortOrder = 2),
        )
        val specs = CommodityCatalog.effective(server)
        assertEquals(listOf(Commodity.CLOVES, Commodity.VANILLA), CommodityCatalog.selectable(specs))
        // Editing an old mint record keeps mint selectable although the Board hid it.
        assertEquals(listOf(Commodity.CLOVES, Commodity.VANILLA, Commodity.MINT), CommodityCatalog.selectable(specs, keep = Commodity.MINT))
    }

    @Test fun boardCanChangeGradingAndRegulation() {
        val server = listOf(CommoditySpec("CARDAMOM", CommodityCategory.POD_SEED, regulated = false, grading = GradingScheme.VANILLA))
        val specs = CommodityCatalog.effective(server)
        assertFalse(CommodityCatalog.regulated(specs, Commodity.CARDAMOM))
        assertEquals(GradingScheme.VANILLA, CommodityCatalog.grading(specs, Commodity.CARDAMOM))
        // Not in the server's list: falls back to the built-in spec.
        assertTrue(CommodityCatalog.regulated(specs, Commodity.GINGER))
    }

    @Test fun emptyServerListFallsBackToEverything() {
        assertEquals(Commodity.entries.toSet(), CommodityCatalog.selectable(CommodityCatalog.effective(emptyList())).toSet())
    }
}
