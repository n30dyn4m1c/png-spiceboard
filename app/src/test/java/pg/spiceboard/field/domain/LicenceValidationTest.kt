package pg.spiceboard.field.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Licence validation: the register state (LicenceCheck) and what a licence permits (TradePermission). */
class LicenceValidationTest {
    private val today = LocalDate.of(2026, 6, 15)
    private fun licence(
        status: String = "ACTIVE",
        issued: String? = "2026-01-01",
        expires: String? = "2026-12-31",
        type: String = "BUYER",
        crops: List<String> = emptyList(),
    ) = LicenceFacts(status, issued, expires, type, crops)

    private fun reason(facts: LicenceFacts?, activity: TradeActivity = TradeActivity.TRADE, crop: Commodity? = Commodity.VANILLA) =
        TradePermission.check(facts, activity, crop, today).reason

    @Test fun normaliseIgnoresCaseSpacesAndDashes() {
        assertEquals("SB123", LicenceCheck.normalise("sb - 123"))
    }

    @Test fun registerStates() {
        assertEquals(LicenceState.VALID, LicenceCheck.state(licence(), today))
        assertEquals(LicenceState.NOT_FOUND, LicenceCheck.state(null, today))
        assertEquals(LicenceState.EXPIRED, LicenceCheck.state(licence(expires = "2026-06-14"), today))
        assertEquals(LicenceState.VALID, LicenceCheck.state(licence(expires = "2026-06-15"), today))
        assertEquals(LicenceState.NOT_YET_VALID, LicenceCheck.state(licence(issued = "2026-07-01"), today))
        assertEquals(LicenceState.EXPIRED, LicenceCheck.state(licence(expires = null), today))
        assertEquals(LicenceState.SUSPENDED, LicenceCheck.state(licence(status = "SUSPENDED"), today))
        assertEquals(LicenceState.REVOKED, LicenceCheck.state(licence(status = "REVOKED"), today))
    }

    @Test fun licenceMustBeInForce() {
        assertNull(reason(licence()))
        assertEquals(PermissionReason.NOT_FOUND, reason(null))
        assertEquals(PermissionReason.EXPIRED, reason(licence(expires = "2025-12-31")))
        assertEquals(PermissionReason.SUSPENDED, reason(licence(status = "SUSPENDED")))
        assertEquals(PermissionReason.REVOKED, reason(licence(status = "REVOKED")))
        assertEquals(PermissionReason.NOT_YET_VALID, reason(licence(issued = "2027-01-01")))
    }

    @Test fun typeMustPermitTheActivity() {
        assertEquals(PermissionReason.WRONG_TYPE, reason(licence(type = "BUYER"), TradeActivity.EXPORT))
        assertEquals(PermissionReason.WRONG_TYPE, reason(licence(type = "BUYER"), TradeActivity.PROCESS))
        assertNull(reason(licence(type = "EXPORTER"), TradeActivity.EXPORT))
        assertNull(reason(licence(type = "EXPORTER"), TradeActivity.TRADE))
        assertNull(reason(licence(type = "PROCESSOR"), TradeActivity.PROCESS))
        assertEquals(PermissionReason.WRONG_TYPE, reason(licence(type = "UNKNOWN_TYPE")))
    }

    @Test fun licenceMustCoverTheCommodity() {
        val vanillaOnly = licence(crops = listOf("VANILLA"))
        assertNull(reason(vanillaOnly, crop = Commodity.VANILLA))
        assertEquals(PermissionReason.COMMODITY_NOT_COVERED, reason(vanillaOnly, crop = Commodity.CARDAMOM))
        assertNull(reason(vanillaOnly, crop = null))
        assertNull(reason(licence(crops = emptyList()), crop = Commodity.CLOVES))
    }

    @Test fun boardConfiguredTypesReplaceTheDefaults() {
        val types = listOf(
            LicenceTypeSpec("BUYER", setOf(TradeActivity.TRADE)),
            LicenceTypeSpec("GROWER_EXPORTER", setOf(TradeActivity.EXPORT)),
        )
        val p = TradePermission.check(licence(type = "GROWER_EXPORTER"), TradeActivity.EXPORT, Commodity.VANILLA, today, types)
        assertTrue(p.allowed)
        val trade = TradePermission.check(licence(type = "GROWER_EXPORTER"), TradeActivity.TRADE, Commodity.VANILLA, today, types)
        assertEquals(PermissionReason.WRONG_TYPE, trade.reason)
        // An empty list (nothing pulled yet) falls back to the defaults rather than refusing everyone.
        assertTrue(TradePermission.check(licence(), TradeActivity.TRADE, null, today, emptyList()).allowed)
    }
}
