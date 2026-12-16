package pg.spiceboard.field.domain

import java.time.LocalDate

/** A licence type as the Board configures it (server table licence_types, migration 004). */
data class LicenceTypeSpec(
    val code: String,
    val permits: Set<TradeActivity>,
    val termMonths: Int = 12,
    val active: Boolean = true,
    val name: String? = null,
    val nameTpi: String? = null,
)

/** Why a licence does not permit an activity. */
enum class PermissionReason { NOT_FOUND, REVOKED, SUSPENDED, NOT_YET_VALID, EXPIRED, WRONG_TYPE, COMMODITY_NOT_COVERED }

data class Permission(val reason: PermissionReason?) {
    val allowed: Boolean get() = reason == null
}

/**
 * Only registered, licensed operators may trade, process or export a regulated spice. The
 * phone's version of the server's rule (backend licensing.py), worked out offline from the
 * register copy: the licence must be in force on the day, its type must permit the activity,
 * and it must cover the commodity.
 */
object TradePermission {
    /** Matches the server's seed, used until the phone has pulled the Board's licence types. */
    val DEFAULT_TYPES: List<LicenceTypeSpec> = listOf(
        LicenceTypeSpec("BUYER", setOf(TradeActivity.TRADE)),
        LicenceTypeSpec("PROCESSOR", setOf(TradeActivity.PROCESS, TradeActivity.TRADE)),
        LicenceTypeSpec("EXPORTER", setOf(TradeActivity.EXPORT, TradeActivity.TRADE)),
    )

    fun check(
        licence: LicenceFacts?,
        activity: TradeActivity,
        commodity: Commodity?,
        today: LocalDate,
        types: List<LicenceTypeSpec> = DEFAULT_TYPES,
    ): Permission {
        val reason = when (LicenceCheck.state(licence, today)) {
            LicenceState.NOT_FOUND -> PermissionReason.NOT_FOUND
            LicenceState.REVOKED -> PermissionReason.REVOKED
            LicenceState.SUSPENDED -> PermissionReason.SUSPENDED
            LicenceState.NOT_YET_VALID -> PermissionReason.NOT_YET_VALID
            LicenceState.EXPIRED -> PermissionReason.EXPIRED
            LicenceState.VALID -> null
        }
        if (reason != null || licence == null) return Permission(reason ?: PermissionReason.NOT_FOUND)
        val type = (types.ifEmpty { DEFAULT_TYPES }).firstOrNull { it.code == licence.licenceType }
        if (type == null || activity !in type.permits) return Permission(PermissionReason.WRONG_TYPE)
        if (commodity != null && licence.commodities.isNotEmpty() && commodity.name !in licence.commodities) {
            return Permission(PermissionReason.COMMODITY_NOT_COVERED)
        }
        return Permission(null)
    }
}
