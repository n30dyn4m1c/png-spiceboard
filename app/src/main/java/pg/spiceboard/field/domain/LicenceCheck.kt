package pg.spiceboard.field.domain

import java.time.LocalDate

/** What the phone can say about a licence number, from the register copy it last downloaded. */
enum class LicenceState { VALID, EXPIRED, NOT_YET_VALID, SUSPENDED, REVOKED, NOT_FOUND }

/** The fields of a register entry the check needs (RegisterLicence on the phone). */
data class LicenceFacts(
    val status: String,
    val issuedOn: String?,
    val expiresOn: String?,
    val licenceType: String? = null,
    /** Empty = every regulated spice. */
    val commodities: List<String> = emptyList(),
)

object LicenceCheck {
    /** Licence numbers are compared without spaces and case: officers type "sb 123" for "SB-123" too. */
    fun normalise(raw: String): String = raw.uppercase().filter { it.isLetterOrDigit() }

    /**
     * Judges a licence on [today]. Dates are ISO yyyy-MM-dd strings from the server. The phone
     * may be weeks out of signal, so expiry is worked out here, not trusted from the server.
     */
    fun state(facts: LicenceFacts?, today: LocalDate): LicenceState {
        if (facts == null) return LicenceState.NOT_FOUND
        when (facts.status) {
            "SUSPENDED" -> return LicenceState.SUSPENDED
            "REVOKED" -> return LicenceState.REVOKED
        }
        val issued = facts.issuedOn?.let(::parseDate)
        val expires = facts.expiresOn?.let(::parseDate)
        return when {
            issued != null && today.isBefore(issued) -> LicenceState.NOT_YET_VALID
            expires == null || today.isAfter(expires) -> LicenceState.EXPIRED
            else -> LicenceState.VALID
        }
    }

    private fun parseDate(s: String): LocalDate? = runCatching { LocalDate.parse(s) }.getOrNull()
}
