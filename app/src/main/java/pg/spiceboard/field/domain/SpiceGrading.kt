package pg.spiceboard.field.domain

/**
 * Limits a lot must meet for one grade of a GENERIC-graded spice (server table `grade_rules`).
 * A null limit is not checked.
 */
data class GradeRule(
    val commodity: String,
    val grade: QualityGrade,
    val maxMoisturePct: Double? = null,
    val maxForeignMatterPct: Double? = null,
    val maxDefectsPct: Double? = null,
)

/**
 * Grade suggestion for dried spices other than vanilla (cardamom, pepper, cloves, ginger, ...).
 *
 * IMPORTANT: like VanillaGrading, the default limits are PLACEHOLDERS modelled on common export
 * practice, NOT the Board's standard. The server's grade_rules replace them as soon as the phone
 * has pulled reference data, and the inspector always picks the final grade.
 */
object GenericGrading {
    /** Above this moisture any dried spice is at serious risk of mould: reject. */
    const val REJECT_ABOVE_MOISTURE = 18.0

    /** Placeholder limits per grade, used when the server has sent none for a commodity. */
    fun defaultRules(commodity: String): List<GradeRule> = listOf(
        GradeRule(commodity, QualityGrade.A, 11.0, 0.5, 2.0),
        GradeRule(commodity, QualityGrade.B, 12.0, 1.0, 5.0),
        GradeRule(commodity, QualityGrade.C, 13.0, 2.0, 10.0),
    )

    /** Returns null when moisture, the one measurement every rule needs, is missing. */
    fun suggest(
        rules: List<GradeRule>,
        moisturePct: Double?,
        foreignMatterPct: Double?,
        defectsPct: Double?,
        mouldPresent: Boolean,
    ): QualityGrade? {
        if (mouldPresent) return QualityGrade.REJECT
        if (moisturePct != null && moisturePct > REJECT_ABOVE_MOISTURE) return QualityGrade.REJECT
        if (moisturePct == null) return null
        val ordered = rules.sortedBy { it.grade.ordinal }
        return ordered.firstOrNull { r ->
            within(moisturePct, r.maxMoisturePct) &&
                within(foreignMatterPct ?: 0.0, r.maxForeignMatterPct) &&
                within(defectsPct ?: 0.0, r.maxDefectsPct)
        }?.grade ?: QualityGrade.D
    }

    private fun within(value: Double, max: Double?) = max == null || value <= max
}

/** What an inspector measured on a lot; which fields matter depends on the grading scheme. */
data class LotMeasurements(
    val lengthCm: Double? = null,
    val moisturePct: Double? = null,
    val colour: BeanColour? = null,
    val splitPct: Double? = null,
    val foreignMatterPct: Double? = null,
    val defectsPct: Double? = null,
    val mouldPresent: Boolean = false,
)

/** Picks the right grading for any regulated commodity. */
object SpiceGrading {
    fun suggest(
        commodity: Commodity,
        scheme: GradingScheme,
        m: LotMeasurements,
        rules: List<GradeRule>,
    ): QualityGrade? = when {
        commodity == Commodity.OTHER -> null
        scheme == GradingScheme.VANILLA ->
            VanillaGrading.suggest(m.lengthCm, m.moisturePct, m.colour, m.mouldPresent, m.splitPct)
        else -> GenericGrading.suggest(
            rules.filter { it.commodity == commodity.name }.ifEmpty { GenericGrading.defaultRules(commodity.name) },
            m.moisturePct, m.foreignMatterPct, m.defectsPct, m.mouldPresent,
        )
    }
}
