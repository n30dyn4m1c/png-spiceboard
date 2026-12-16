package pg.spiceboard.field.domain

/**
 * How a Spice Inspector's audit is judged. The inspector picks the outcome; the app suggests the
 * outcome the checklist implies and asks for written findings when the inspector chooses a
 * milder one (the same audit trail as overriding a suggested grade).
 */
object AuditRules {
    /**
     * Any failed critical item, or a business whose licence does not permit what it is doing,
     * is NON_COMPLIANT; any other failed item is MINOR_ISSUES.
     */
    fun suggest(failed: Collection<AuditCheck>, licence: Permission?): AuditOutcome = when {
        failed.any { it.critical } -> AuditOutcome.NON_COMPLIANT
        licence != null && !licence.allowed -> AuditOutcome.NON_COMPLIANT
        failed.isNotEmpty() -> AuditOutcome.MINOR_ISSUES
        else -> AuditOutcome.COMPLIANT
    }

    /** Findings must be written down for anything but a clean audit, or a milder outcome than suggested. */
    fun findingsRequired(chosen: AuditOutcome, suggested: AuditOutcome): Boolean =
        chosen != AuditOutcome.COMPLIANT || chosen.ordinal < suggested.ordinal

    /** A non-compliant audit opens a compliance case, so it reaches the enforcement queue. */
    fun opensCase(outcome: AuditOutcome): Boolean = outcome == AuditOutcome.NON_COMPLIANT

    /** The activity a business at this stage must be licensed for. */
    fun activityFor(stage: AuditStage): TradeActivity = when (stage) {
        AuditStage.PRODUCTION_DRYING, AuditStage.HANDLING_GRADING, AuditStage.PACKING -> TradeActivity.PROCESS
        AuditStage.STORAGE, AuditStage.TRANSPORT -> TradeActivity.TRADE
    }
}
