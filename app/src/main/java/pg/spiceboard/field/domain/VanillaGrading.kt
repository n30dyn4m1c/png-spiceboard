package pg.spiceboard.field.domain

/**
 * Suggests a grade for cured vanilla from the measurements an inspector takes.
 *
 * IMPORTANT: the thresholds below are PLACEHOLDERS modelled on common export practice
 * (long, supple, dark beans at roughly 25-38% moisture fetch the top grade). They have
 * NOT been confirmed against the Spice Board's official grading standard. The inspector
 * always picks the final grade; the app only suggests one, and asks for a reason when the
 * final grade differs. Replace [DEFAULT] once the Board confirms its standard.
 */
data class GradingThresholds(
    val gradeAMinLengthCm: Double = 16.0,
    val gradeBMinLengthCm: Double = 14.0,
    val gradeCMinLengthCm: Double = 11.0,
    val gradeAMoisture: ClosedFloatingPointRange<Double> = 28.0..38.0,
    val gradeBMoisture: ClosedFloatingPointRange<Double> = 25.0..38.0,
    val gradeCMoisture: ClosedFloatingPointRange<Double> = 20.0..38.0,
    /** Above this, beans are at serious risk of mould in storage. */
    val rejectAboveMoisture: Double = 40.0,
    val gradeAMaxSplitPct: Double = 10.0,
    val gradeBMaxSplitPct: Double = 25.0,
)

object VanillaGrading {
    val DEFAULT = GradingThresholds()

    /** Returns null when there is not enough information to suggest anything. */
    fun suggest(
        lengthCm: Double?,
        moisturePct: Double?,
        colour: BeanColour?,
        mouldPresent: Boolean,
        splitPct: Double?,
        t: GradingThresholds = DEFAULT,
    ): QualityGrade? {
        // Hard rejects first; these need no other measurement.
        if (mouldPresent) return QualityGrade.REJECT
        if (colour == BeanColour.GREEN_UNCURED) return QualityGrade.REJECT
        if (moisturePct != null && moisturePct > t.rejectAboveMoisture) return QualityGrade.REJECT

        if (lengthCm == null || moisturePct == null || colour == null) return null
        val splits = splitPct ?: 0.0

        val dark = colour == BeanColour.DARK_BROWN_BLACK
        val darkOrBrown = dark || colour == BeanColour.BROWN

        return when {
            dark && lengthCm >= t.gradeAMinLengthCm && moisturePct in t.gradeAMoisture &&
                splits <= t.gradeAMaxSplitPct -> QualityGrade.A
            darkOrBrown && lengthCm >= t.gradeBMinLengthCm && moisturePct in t.gradeBMoisture &&
                splits <= t.gradeBMaxSplitPct -> QualityGrade.B
            colour != BeanColour.LIGHT_OR_PATCHY && lengthCm >= t.gradeCMinLengthCm &&
                moisturePct in t.gradeCMoisture -> QualityGrade.C
            else -> QualityGrade.D
        }
    }
}
