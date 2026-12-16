package pg.spiceboard.field.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BountyEligibilityTest {
    private val band = PriceBand("VANILLA", levyTriggerToea = 3000, bountyFloorToea = 1500, bountySharePct = 50.0, priceToea = 1000)

    @Test fun halfTheGapBelowTheFloor() {
        val b = BountyEligibility.check(band)
        assertTrue(b.eligible)
        assertEquals(250L, b.rateToeaPerKg)
        assertEquals(25_000L, BountyEligibility.amountToea(250, 100.0))
    }

    @Test fun capAndRoundingDown() {
        assertEquals(100L, BountyEligibility.check(band.copy(bountyCapToea = 100)).rateToeaPerKg)
        // 33.3% of the K5 gap is 166.5 toea: rounded down, as the server does.
        assertEquals(166L, BountyEligibility.check(band.copy(bountySharePct = 33.3)).rateToeaPerKg)
    }

    @Test fun reasons() {
        fun reason(b: PriceBand?, price: Long? = b?.priceToea) = BountyEligibility.check(b, price).reason
        assertEquals(BountyReason.PRICE_NOT_BELOW_FLOOR, reason(band, 1500))
        assertEquals(BountyReason.NO_PRICE, reason(band.copy(priceToea = null)))
        assertEquals(BountyReason.NO_FLOOR, reason(band.copy(bountyFloorToea = null)))
        assertEquals(BountyReason.ACCOUNT_CLOSED, reason(band.copy(active = false)))
        assertEquals(BountyReason.NO_ACCOUNT, reason(null))
        assertFalse(BountyEligibility.check(band.copy(bountySharePct = 0.0)).eligible)
    }
}
