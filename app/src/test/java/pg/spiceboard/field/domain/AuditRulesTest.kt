package pg.spiceboard.field.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditRulesTest {
    private val ok = Permission(null)

    @Test fun cleanAuditIsCompliant() {
        assertEquals(AuditOutcome.COMPLIANT, AuditRules.suggest(emptyList(), ok))
        assertEquals(AuditOutcome.COMPLIANT, AuditRules.suggest(emptyList(), null))
    }

    @Test fun minorAndCriticalFailures() {
        assertEquals(AuditOutcome.MINOR_ISSUES, AuditRules.suggest(listOf(AuditCheck.RECORDS_KEPT), ok))
        assertEquals(AuditOutcome.NON_COMPLIANT, AuditRules.suggest(listOf(AuditCheck.RECORDS_KEPT, AuditCheck.PEST_CONTROL), ok))
    }

    @Test fun unlicensedBusinessIsNonCompliant() {
        assertEquals(AuditOutcome.NON_COMPLIANT, AuditRules.suggest(emptyList(), Permission(PermissionReason.EXPIRED)))
    }

    @Test fun findingsNeededForAnythingButACleanAgreedResult() {
        assertFalse(AuditRules.findingsRequired(AuditOutcome.COMPLIANT, AuditOutcome.COMPLIANT))
        assertTrue(AuditRules.findingsRequired(AuditOutcome.MINOR_ISSUES, AuditOutcome.MINOR_ISSUES))
        // Milder than suggested: the reason must be written down.
        assertTrue(AuditRules.findingsRequired(AuditOutcome.COMPLIANT, AuditOutcome.NON_COMPLIANT))
    }

    @Test fun onlyNonCompliantOpensACase() {
        assertTrue(AuditRules.opensCase(AuditOutcome.NON_COMPLIANT))
        assertFalse(AuditRules.opensCase(AuditOutcome.MINOR_ISSUES))
        assertFalse(AuditRules.opensCase(AuditOutcome.COMPLIANT))
    }

    @Test fun everyStageHasItsOwnChecksPlusTheCommonOnes() {
        AuditStage.entries.forEach { stage ->
            val checks = AuditCheck.forStage(stage)
            assertTrue(AuditCheck.LICENCE_DISPLAYED in checks)
            assertTrue(checks.any { it.stage == stage })
            assertTrue(checks.all { it.stage == null || it.stage == stage })
        }
        assertEquals(TradeActivity.PROCESS, AuditRules.activityFor(AuditStage.PRODUCTION_DRYING))
        assertEquals(TradeActivity.TRADE, AuditRules.activityFor(AuditStage.TRANSPORT))
    }
}
