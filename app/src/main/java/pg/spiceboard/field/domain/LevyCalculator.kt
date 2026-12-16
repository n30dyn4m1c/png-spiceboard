package pg.spiceboard.field.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

enum class LevyKind { EXPORT, STABILIZATION }
enum class LevyBasis { PER_KG, PCT_FOB }

/** A levy rate as the Board configures it (server table levy_rates, migration 005). */
data class LevyRate(
    val kind: LevyKind,
    val commodity: String,
    /** Null = every grade. */
    val grade: String?,
    val basis: LevyBasis,
    /** Toea per kg, or percent of FOB value. */
    val rate: Double,
    val effectiveFrom: LocalDate,
    val effectiveTo: LocalDate? = null,
)

/**
 * A spice's Stabilization Fund price band and its latest monthly reference price (server
 * finance.price_bands). Prices are toea per kg.
 */
data class PriceBand(
    val commodity: String,
    val active: Boolean = true,
    val levyTriggerToea: Long? = null,
    val bountyFloorToea: Long? = null,
    val bountySharePct: Double = 50.0,
    val bountyCapToea: Long? = null,
    val pricePeriod: String? = null,
    val priceToea: Long? = null,
)

enum class LevyProblem { RATE_MISSING, FOB_MISSING }

/** An estimate for one lot. [exportToea] is null when it cannot be worked out (see [problems]). */
data class LevyEstimate(
    val exportToea: Long?,
    val stabilizationToea: Long,
    val stabilizationCollected: Boolean,
    val problems: Set<LevyProblem>,
) {
    val totalToea: Long? get() = exportToea?.plus(stabilizationToea)
}

/**
 * The export levy and stabilization levy a lot would attract, worked out offline from the Board's
 * rates. The same rules as the server's levy.py; the server's assessment at export clearance is
 * the one that counts, this is a guide for officers and growers.
 *
 *  - The rate in force on the day applies; a grade's own rate beats the all-grades rate.
 *  - The stabilization levy is collected only in a favourable market: the latest reference price
 *    at or above the spice's levy trigger (or always, when no trigger is set).
 *  - Amounts round half-up to the toea.
 */
object LevyCalculator {
    fun rateFor(rates: List<LevyRate>, kind: LevyKind, commodity: String, grade: String?, on: LocalDate): LevyRate? {
        val g = grade?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        return rates
            .filter { it.kind == kind && it.commodity == commodity }
            .filter { !it.effectiveFrom.isAfter(on) && (it.effectiveTo == null || !it.effectiveTo.isBefore(on)) }
            .filter { it.grade == null || it.grade == g }
            .sortedWith(compareBy<LevyRate> { it.grade == null }.thenByDescending { it.effectiveFrom })
            .firstOrNull()
    }

    /** Null when a percentage rate meets a lot with no FOB value. */
    fun amount(rate: LevyRate, quantityKg: Double, fobValueToea: Long?): Long? {
        val r = BigDecimal.valueOf(rate.rate)
        val v = when (rate.basis) {
            LevyBasis.PER_KG -> r.multiply(BigDecimal.valueOf(quantityKg))
            LevyBasis.PCT_FOB -> r.multiply(BigDecimal.valueOf(fobValueToea ?: return null)).divide(BigDecimal(100))
        }
        return v.setScale(0, RoundingMode.HALF_UP).toLong()
    }

    fun marketFavourable(band: PriceBand?): Boolean {
        if (band == null || !band.active) return false
        val trigger = band.levyTriggerToea ?: return true
        val price = band.priceToea ?: return false
        return price >= trigger
    }

    fun estimate(
        commodity: String,
        grade: String?,
        quantityKg: Double,
        fobValueToea: Long?,
        on: LocalDate,
        rates: List<LevyRate>,
        bands: List<PriceBand>,
    ): LevyEstimate {
        val problems = mutableSetOf<LevyProblem>()
        val exportRate = rateFor(rates, LevyKind.EXPORT, commodity, grade, on)
        val export = if (exportRate == null) {
            problems += LevyProblem.RATE_MISSING
            null
        } else {
            amount(exportRate, quantityKg, fobValueToea).also { if (it == null) problems += LevyProblem.FOB_MISSING }
        }
        val favourable = marketFavourable(bands.firstOrNull { it.commodity == commodity })
        val stabRate = if (favourable) rateFor(rates, LevyKind.STABILIZATION, commodity, grade, on) else null
        val stab = stabRate?.let { r -> amount(r, quantityKg, fobValueToea).also { if (it == null) problems += LevyProblem.FOB_MISSING } }
        return LevyEstimate(export, stab ?: 0L, stabRate != null, problems)
    }
}
