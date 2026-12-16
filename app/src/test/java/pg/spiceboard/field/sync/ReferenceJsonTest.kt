package pg.spiceboard.field.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pg.spiceboard.field.domain.Commodity
import pg.spiceboard.field.domain.CommodityCategory
import pg.spiceboard.field.domain.GradingScheme
import pg.spiceboard.field.domain.QualityGrade
import pg.spiceboard.field.domain.TradeActivity
import pg.spiceboard.field.domain.TradePermission

class ReferenceJsonTest {
    private val body = """
        {"etag": "abc",
         "commodities": [
           {"code": "VANILLA", "name": "Vanilla", "name_tpi": "Vanila", "category": "POD_SEED", "includes": null,
            "regulated": true, "active": true, "grading": "VANILLA", "sort_order": 10},
           {"code": "CHILLI", "name": "Chillies", "category": "FRUIT_BUD_LEAF", "includes": "paprika, pimento, tabasco",
            "regulated": true, "active": true, "grading": "GENERIC", "sort_order": 110},
           {"code": "SAFFRON", "name": "Saffron", "category": "SOME_NEW_GROUP", "grading": "GENERIC"}
         ],
         "grade_rules": [
           {"commodity": "CHILLI", "grade": "A", "max_moisture_pct": 12.0, "max_foreign_matter_pct": null, "max_defects_pct": 3},
           {"commodity": "CHILLI", "grade": "Z", "max_moisture_pct": 99}
         ],
         "something_newer": [1, 2, 3]}
    """.trimIndent()

    @Test fun parsesCommoditiesAndRulesSkippingWhatItDoesNotKnow() {
        val ref = ReferenceJson.parse(body)
        assertEquals(listOf("VANILLA", "CHILLI"), ref.commodities.map { it.code })
        val chilli = ref.commodities[1]
        assertEquals(CommodityCategory.FRUIT_BUD_LEAF, chilli.category)
        assertEquals("paprika, pimento, tabasco", chilli.includes)
        assertNull(ref.commodities[0].includes)
        assertEquals(GradingScheme.VANILLA, ref.gradingFor(Commodity.VANILLA))
        assertEquals(1, ref.gradeRules.size)
        assertEquals(QualityGrade.A, ref.gradeRules[0].grade)
        assertNull(ref.gradeRules[0].maxForeignMatterPct)
        assertEquals(3.0, ref.gradeRules[0].maxDefectsPct!!, 0.0)
    }

    @Test fun emptySnapshotKeepsDefaults() {
        val ref = ReferenceJson.parse("{}")
        assertEquals(Commodity.entries.size, ref.selectableCommodities().size)
    }

    @Test fun parsesLicenceTypesAndFallsBackToDefaults() {
        val ref = ReferenceJson.parse(
            """{"licence_types": [
                 {"code": "EXPORTER", "name": "Exporter", "permits": ["EXPORT", "TRADE", "FLY"], "term_months": 24, "active": true},
                 {"name": "no code"}
               ]}""",
        )
        assertEquals(1, ref.licenceTypes.size)
        val t = ref.licenceTypes[0]
        assertEquals(setOf(TradeActivity.EXPORT, TradeActivity.TRADE), t.permits)
        assertEquals(24, t.termMonths)
        assertEquals(TradePermission.DEFAULT_TYPES, ReferenceJson.parse("{}").effectiveLicenceTypes)
    }

    @Test fun parsesLevyRatesAndPriceBands() {
        val ref = ReferenceJson.parse(
            """{"levy_rates": [
                 {"id": "x", "kind": "EXPORT", "commodity": "VANILLA", "grade": null, "basis": "PER_KG", "rate": 1500.0,
                  "effective_from": "2026-01-01", "effective_to": null},
                 {"kind": "ROYALTY", "commodity": "VANILLA", "basis": "PER_KG", "rate": 1, "effective_from": "2026-01-01"}
               ],
               "price_bands": [
                 {"commodity": "VANILLA", "active": true, "levy_trigger_toea_per_kg": 3000, "bounty_floor_toea_per_kg": 1500,
                  "bounty_share_pct": 50.0, "bounty_cap_toea_per_kg": null, "period": "2026-10", "price_toea_per_kg": 1000}
               ]}""",
        )
        assertEquals(1, ref.levyRates.size)
        assertEquals(java.time.LocalDate.of(2026, 1, 1), ref.levyRates[0].effectiveFrom)
        assertNull(ref.levyRates[0].grade)
        assertEquals(1000L, ref.priceBand(Commodity.VANILLA)!!.priceToea)
        assertNull(ref.priceBand(Commodity.VANILLA)!!.bountyCapToea)
        assertEquals(250L, ref.bounty(Commodity.VANILLA).rateToeaPerKg)
    }
}
