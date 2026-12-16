package pg.spiceboard.field.domain

/**
 * The Board's configurable reference data as the phone last received it (see the server's
 * reference.py). Every list falls back to built-in defaults when empty, so a phone that has
 * never synced still works.
 */
data class ReferenceData(
    val commodities: List<CommoditySpec> = emptyList(),
    val gradeRules: List<GradeRule> = emptyList(),
    val licenceTypes: List<LicenceTypeSpec> = emptyList(),
    val levyRates: List<LevyRate> = emptyList(),
    val priceBands: List<PriceBand> = emptyList(),
) {
    val effectiveLicenceTypes: List<LicenceTypeSpec> get() = licenceTypes.ifEmpty { TradePermission.DEFAULT_TYPES }

    val effectiveCommodities: List<CommoditySpec> get() = CommodityCatalog.effective(commodities)

    fun gradingFor(commodity: Commodity): GradingScheme = CommodityCatalog.grading(effectiveCommodities, commodity)

    fun selectableCommodities(keep: Commodity? = null): List<Commodity> =
        CommodityCatalog.selectable(effectiveCommodities, keep)

    fun suggestGrade(commodity: Commodity, m: LotMeasurements): QualityGrade? =
        SpiceGrading.suggest(commodity, gradingFor(commodity), m, gradeRules)

    /** Estimated levies on a lot of a regulated spice; null for an unregulated one or before any rate is set. */
    fun estimateLevy(commodity: Commodity, grade: QualityGrade?, quantityKg: Double, on: java.time.LocalDate): LevyEstimate? {
        if (levyRates.isEmpty() || !CommodityCatalog.regulated(effectiveCommodities, commodity)) return null
        return LevyCalculator.estimate(commodity.name, grade?.name, quantityKg, null, on, levyRates, priceBands)
    }

    fun priceBand(commodity: Commodity): PriceBand? = priceBands.firstOrNull { it.commodity == commodity.name }

    fun bounty(commodity: Commodity): Bounty = BountyEligibility.check(priceBand(commodity))

    companion object {
        val DEFAULT = ReferenceData()
    }
}
