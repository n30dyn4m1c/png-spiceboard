package pg.spiceboard.field.data.repo

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import pg.spiceboard.field.data.db.AppDatabase
import pg.spiceboard.field.data.model.ComplianceCase
import pg.spiceboard.field.data.model.RegisterLicence
import pg.spiceboard.field.data.model.SiteAudit
import pg.spiceboard.field.domain.Commodity
import pg.spiceboard.field.domain.LicenceCheck
import pg.spiceboard.field.domain.LicenceFacts
import pg.spiceboard.field.domain.LicenceTypeSpec
import pg.spiceboard.field.domain.Permission
import pg.spiceboard.field.domain.TradeActivity
import pg.spiceboard.field.domain.TradePermission
import java.time.LocalDate
import java.time.ZoneId

/** Licence checks against the phone's register copy, compliance cases and site audits. */
class EnforcementRepository(private val db: AppDatabase) {
    fun searchRegister(query: String): Flow<List<RegisterLicence>> =
        db.registerDao().search(query.trim(), LicenceCheck.normalise(query))

    fun registerCount(): Flow<Int> = db.registerDao().count()

    suspend fun licence(licenceNo: String): RegisterLicence? =
        licenceNo.takeIf { it.isNotBlank() }?.let { db.registerDao().byKey(LicenceCheck.normalise(it)) }

    /** May the holder of [licenceNo] do [activity] with [commodity] today (Papua New Guinea time)? */
    suspend fun permission(
        licenceNo: String,
        activity: TradeActivity,
        commodity: Commodity?,
        types: List<LicenceTypeSpec>,
    ): Permission = TradePermission.check(licence(licenceNo)?.facts(), activity, commodity, today(), types)

    suspend fun saveCase(case: ComplianceCase) = db.caseDao().upsert(case)
    fun recentCases(limit: Int = 50): Flow<List<ComplianceCase>> = db.caseDao().recent(limit)

    /** A non-compliant audit and its compliance case are saved together or not at all. */
    suspend fun saveAudit(audit: SiteAudit, case: ComplianceCase?) = db.withTransaction {
        case?.let { db.caseDao().upsert(it) }
        db.auditDao().upsert(audit)
    }

    fun recentAudits(limit: Int = 50): Flow<List<SiteAudit>> = db.auditDao().recent(limit)

    companion object {
        private val PNG: ZoneId = ZoneId.of("Pacific/Port_Moresby")
        fun today(): LocalDate = LocalDate.now(PNG)
    }
}

fun RegisterLicence.facts() = LicenceFacts(status, issuedOn, expiresOn, licenceType, commodities)
