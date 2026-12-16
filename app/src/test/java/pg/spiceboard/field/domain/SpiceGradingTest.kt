package pg.spiceboard.field.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpiceGradingTest {
    private val ref = ReferenceData.DEFAULT
    private fun g(c: Commodity, m: LotMeasurements, r: ReferenceData = ref) = r.suggestGrade(c, m)

    @Test fun cleanDryPepperIsA() = assertEquals(QualityGrade.A, g(Commodity.PEPPER, LotMeasurements(moisturePct = 10.5, foreignMatterPct = 0.2, defectsPct = 1.0)))
    @Test fun dirtyCardamomDropsToC() = assertEquals(QualityGrade.C, g(Commodity.CARDAMOM, LotMeasurements(moisturePct = 11.0, foreignMatterPct = 1.8)))
    @Test fun dampGingerIsD() = assertEquals(QualityGrade.D, g(Commodity.GINGER, LotMeasurements(moisturePct = 15.0)))
    @Test fun wetChilliIsReject() = assertEquals(QualityGrade.REJECT, g(Commodity.CHILLI, LotMeasurements(moisturePct = 25.0)))
    @Test fun mouldyClovesAreReject() = assertEquals(QualityGrade.REJECT, g(Commodity.CLOVES, LotMeasurements(mouldPresent = true)))
    @Test fun noMoistureNoSuggestion() = assertNull(g(Commodity.TURMERIC, LotMeasurements(foreignMatterPct = 0.1)))
    @Test fun otherIsNeverGraded() = assertNull(g(Commodity.OTHER, LotMeasurements(moisturePct = 10.0)))

    @Test fun vanillaStillUsesBeanGrading() = assertEquals(
        QualityGrade.A,
        g(Commodity.VANILLA, LotMeasurements(lengthCm = 17.0, moisturePct = 32.0, colour = BeanColour.DARK_BROWN_BLACK)),
    )

    @Test fun boardRulesReplacePlaceholders() {
        val strict = ReferenceData(gradeRules = listOf(GradeRule("MINT", QualityGrade.A, maxMoisturePct = 8.0)))
        val m = LotMeasurements(moisturePct = 10.0)
        assertEquals(QualityGrade.A, g(Commodity.MINT, m))
        // Only an A rule is configured, so a lot that misses it is D.
        assertEquals(QualityGrade.D, g(Commodity.MINT, m, strict))
        assertEquals(QualityGrade.A, g(Commodity.MINT, LotMeasurements(moisturePct = 7.5), strict))
    }
}
