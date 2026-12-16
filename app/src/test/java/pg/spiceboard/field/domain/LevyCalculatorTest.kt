package pg.spiceboard.field.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The same cases as the server's test_finance.py / test_clearances.py. */
class LevyCalculatorTest {
    private fun d(s: String) = LocalDate.parse(s)
    private val rates = listOf(
        LevyRate(LevyKind.EXPORT, "VANILLA", null, LevyBasis.PER_KG, 1500.0, d("2026-01-01")),
        LevyRate(LevyKind.EXPORT, "VANILLA", "A", LevyBasis.PER_KG, 2000.0, d("2026-01-01")),
        LevyRate(LevyKind.EXPORT, "VANILLA", null, LevyBasis.PER_KG, 1800.0, d("2026-07-01")),
        LevyRate(LevyKind.EXPORT, "CARDAMOM", null, LevyBasis.PCT_FOB, 2.5, d("2026-01-01")),
        LevyRate(LevyKind.EXPORT, "PEPPER", null, LevyBasis.PER_KG, 100.0, d("2026-01-01"), d("2026-06-30")),
        LevyRate(LevyKind.STABILIZATION, "VANILLA", null, LevyBasis.PER_KG, 500.0, d("2026-01-01")),
    )

    private fun rate(grade: String?, on: String, c: String = "VANILLA") =
        LevyCalculator.rateFor(rates, LevyKind.EXPORT, c, grade, d(on))?.rate

    @Test fun gradeRateBeatsAllGradesAndNewestWins() {
        assertEquals(2000.0, rate("A", "2026-03-01")!!, 0.0)
        assertEquals(2000.0, rate("a", "2026-08-01")!!, 0.0)
        assertEquals(1500.0, rate("B", "2026-03-01")!!, 0.0)
        assertEquals(1800.0, rate(null, "2026-08-01")!!, 0.0)
        assertNull(rate(null, "2025-12-31"))
    }

    @Test fun ratesEndOnTheirLastDay() {
        assertEquals(100.0, rate(null, "2026-06-30", "PEPPER")!!, 0.0)
        assertNull(rate(null, "2026-07-01", "PEPPER"))
    }

    @Test fun amountsPerKgAndPercentOfFob() {
        val perKg = rates[0]
        assertEquals(225_000L, LevyCalculator.amount(perKg, 150.0, null))
        assertEquals(1L, LevyCalculator.amount(perKg.copy(rate = 1.0), 0.5, null))          // half-up
        val pct = rates[3]
        assertEquals(25_000L, LevyCalculator.amount(pct, 100.0, 1_000_000))
        assertNull(LevyCalculator.amount(pct, 100.0, null))
    }

    @Test fun stabilizationOnlyInAFavourableMarket() {
        val band = PriceBand("VANILLA", levyTriggerToea = 3000, priceToea = 4000)
        val high = LevyCalculator.estimate("VANILLA", "A", 200.0, null, d("2026-12-01"), rates, listOf(band))
        assertEquals(400_000L, high.exportToea)
        assertEquals(100_000L, high.stabilizationToea)
        assertTrue(high.stabilizationCollected)
        assertEquals(500_000L, high.totalToea)

        val low = LevyCalculator.estimate("VANILLA", "A", 200.0, null, d("2026-12-01"), rates, listOf(band.copy(priceToea = 2999)))
        assertEquals(0L, low.stabilizationToea)
        assertFalse(low.stabilizationCollected)
        assertFalse(LevyCalculator.marketFavourable(band.copy(priceToea = null)))
        assertTrue(LevyCalculator.marketFavourable(band.copy(levyTriggerToea = null, priceToea = null)))
        assertFalse(LevyCalculator.marketFavourable(band.copy(active = false)))
        assertFalse(LevyCalculator.marketFavourable(null))
    }

    @Test fun problemsAreReportedNotGuessed() {
        val none = LevyCalculator.estimate("CLOVES", null, 10.0, null, d("2026-03-01"), rates, emptyList())
        assertNull(none.exportToea)
        assertEquals(setOf(LevyProblem.RATE_MISSING), none.problems)
        val fob = LevyCalculator.estimate("CARDAMOM", null, 10.0, null, d("2026-03-01"), rates, emptyList())
        assertEquals(setOf(LevyProblem.FOB_MISSING), fob.problems)
    }

    @Test fun referenceDataSkipsUnregulatedSpicesAndEmptyRates() {
        val ref = ReferenceData(levyRates = rates)
        assertNull(ref.estimateLevy(Commodity.OTHER, null, 10.0, d("2026-03-01")))
        assertEquals(15_000L, ref.estimateLevy(Commodity.VANILLA, QualityGrade.B, 10.0, d("2026-03-01"))!!.exportToea)
        assertNull(ReferenceData().estimateLevy(Commodity.VANILLA, null, 10.0, d("2026-03-01")))
    }
}
