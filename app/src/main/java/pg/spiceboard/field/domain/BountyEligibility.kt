package pg.spiceboard.field.domain

import java.math.BigDecimal
import java.math.RoundingMode

/** Why no grower bounty is payable. */
enum class BountyReason { NO_ACCOUNT, ACCOUNT_CLOSED, NO_FLOOR, NO_PRICE, PRICE_NOT_BELOW_FLOOR }

data class Bounty(val rateToeaPerKg: Long?, val reason: BountyReason?) {
    val eligible: Boolean get() = rateToeaPerKg != null
}

/**
 * Spice Stabilization Fund bounties: when a spice's monthly reference price falls below its
 * bounty floor, growers may claim share% of the gap per kg (capped), paid from that spice's own
 * account. The same rule as the server's levy.bounty_rate; the Board assesses and pays claims,
 * the phone only tells the grower where they stand.
 */
object BountyEligibility {
    fun check(band: PriceBand?, priceToea: Long? = band?.priceToea): Bounty {
        if (band == null) return Bounty(null, BountyReason.NO_ACCOUNT)
        if (!band.active) return Bounty(null, BountyReason.ACCOUNT_CLOSED)
        val floor = band.bountyFloorToea ?: return Bounty(null, BountyReason.NO_FLOOR)
        val price = priceToea ?: return Bounty(null, BountyReason.NO_PRICE)
        if (price >= floor) return Bounty(null, BountyReason.PRICE_NOT_BELOW_FLOOR)
        var rate = BigDecimal.valueOf(floor - price).multiply(BigDecimal.valueOf(band.bountySharePct))
            .divide(BigDecimal(100)).setScale(0, RoundingMode.DOWN).toLong()
        band.bountyCapToea?.let { rate = minOf(rate, it) }
        return if (rate > 0) Bounty(rate, null) else Bounty(null, BountyReason.PRICE_NOT_BELOW_FLOOR)
    }

    /** Bounty for [quantityKg], rounded half-up to the toea (server: round(rate * kg)). */
    fun amountToea(rateToeaPerKg: Long, quantityKg: Double): Long = Money.totalToea(quantityKg, rateToeaPerKg)
}
