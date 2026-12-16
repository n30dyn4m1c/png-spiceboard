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
) {
    val effectiveLicenceTypes: List<LicenceTypeSpec> get() = licenceTypes.ifEmpty { TradePermission.DEFAULT_TYPES }

    val effectiveCommodities: List<CommoditySpec> get() = CommodityCatalog.effective(commodities)

    fun gradingFor(commodity: Commodity): GradingScheme = CommodityCatalog.grading(effectiveCommodities, commodity)

    fun selectableCommodities(keep: Commodity? = null): List<Commodity> =
        CommodityCatalog.selectable(effectiveCommodities, keep)

    fun suggestGrade(commodity: Commodity, m: LotMeasurements): QualityGrade? =
        SpiceGrading.suggest(commodity, gradingFor(commodity), m, gradeRules)

    companion object {
        val DEFAULT = ReferenceData()
    }
}
