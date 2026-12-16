package pg.spiceboard.field.sync

import android.content.SharedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import pg.spiceboard.field.data.db.AppDatabase
import pg.spiceboard.field.data.repo.ReferenceRepository
import pg.spiceboard.field.domain.SyncStatus
import pg.spiceboard.field.data.model.ComplianceCase
import pg.spiceboard.field.data.model.Farmer
import pg.spiceboard.field.data.model.Harvest
import pg.spiceboard.field.data.model.InspectionLot
import pg.spiceboard.field.data.model.Plot
import pg.spiceboard.field.data.model.Purchase
import pg.spiceboard.field.data.model.RecordMeta
import pg.spiceboard.field.data.model.RegisterLicence
import pg.spiceboard.field.data.model.SiteAudit
import pg.spiceboard.field.data.model.User
import pg.spiceboard.field.data.model.Visit

/** Everything waiting to upload, in dependency order (farmers before plots, etc.). */
data class SyncBatch(
    val farmers: List<Farmer>,
    val plots: List<Plot>,
    val visits: List<Visit>,
    val harvests: List<Harvest>,
    val purchases: List<Purchase>,
    val inspections: List<InspectionLot>,
    val cases: List<ComplianceCase> = emptyList(),
    val audits: List<SiteAudit> = emptyList(),
    /** Every officer on this phone (name and role only), so the dashboard can show who collected what. */
    val officers: List<User> = emptyList(),
) {
    val isEmpty: Boolean
        get() = farmers.isEmpty() && plots.isEmpty() && visits.isEmpty() &&
            harvests.isEmpty() && purchases.isEmpty() && inspections.isEmpty() && cases.isEmpty() && audits.isEmpty()
}

enum class RecordTable { FARMER, PLOT, VISIT, HARVEST, PURCHASE, INSPECTION, CASE, AUDIT }

/** The server names exactly which (record, version) pairs it stored, or parked as a conflict. */
data class AcceptedRecord(val table: RecordTable, val id: String, val version: Int)

sealed interface PushResult {
    data object NotConfigured : PushResult
    /**
     * [records] were stored. [conflicts] were not (an older version, a competing edit or invalid
     * data); the server keeps them for review and the phone marks them CONFLICT so it stops
     * resending. Editing such a record again makes it PENDING with a higher version.
     */
    data class Accepted(
        val records: List<AcceptedRecord>,
        val conflicts: List<AcceptedRecord> = emptyList(),
    ) : PushResult
    /** The device token was refused: the phone was revoked or never enrolled. */
    data object Unauthorized : PushResult
    data class Failed(val retryable: Boolean, val message: String) : PushResult
}

/**
 * The one place the backend plugs in: [HttpRemoteApi] in production, fakes in tests.
 * Users' PIN hashes are deliberately not part of [SyncBatch].
 */
interface RemoteApi {
    suspend fun push(batch: SyncBatch): PushResult

    /** One page of shared records and reference data changed since the given cursor and etags. */
    suspend fun pull(cursor: String?, registerEtag: String?, referenceEtag: String?): PullResult =
        PullResult.NotConfigured
}

/** The server's licence register, replaced whole on the phone. */
data class RegisterSnapshot(val etag: String, val licences: List<RegisterLicence>)

/** The Board's reference data, kept as the server's JSON (see ReferenceJson). */
data class ReferenceSnapshot(val etag: String, val body: String)

sealed interface PullResult {
    data object NotConfigured : PullResult
    data object Unauthorized : PullResult
    data class Failed(val retryable: Boolean, val message: String) : PullResult
    data class Page(
        val farmers: List<Farmer>,
        val plots: List<Plot>,
        /** Null when the phone's copy is current. */
        val register: RegisterSnapshot?,
        val reference: ReferenceSnapshot?,
        val cursor: String?,
        val more: Boolean,
    ) : PullResult
}

/**
 * Whether a record pulled from the server may replace the phone's copy. Local edits that have
 * not been accepted yet (PENDING) or that the server refused (CONFLICT) always win: the officer's
 * work is never overwritten. A SYNCED copy is replaced by the same or a newer version.
 */
object PullMerge {
    fun shouldReplace(local: RecordMeta?, incoming: RecordMeta): Boolean =
        local == null || (local.syncStatus == SyncStatus.SYNCED && incoming.version >= local.version)
}

// Stored by name in preferences: add new values, never rename.
enum class SyncOutcome { NEVER, NOT_CONFIGURED, NOTHING_TO_SEND, SUCCESS, FAILED, NOT_ENROLLED }

data class SyncStatusInfo(val lastAttemptAt: Long?, val outcome: SyncOutcome)

class SyncRepository(
    private val db: AppDatabase,
    private val api: RemoteApi,
    private val prefs: SharedPreferences,
    private val reference: ReferenceRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _status = MutableStateFlow(loadStatus())
    val status: StateFlow<SyncStatusInfo> = _status

    /** Total records not yet uploaded, for the home screen. */
    val pendingCount: Flow<Int> = combine(
        listOf(
            db.farmerDao().pendingCount(), db.plotDao().pendingCount(), db.visitDao().pendingCount(),
            db.harvestDao().pendingCount(), db.purchaseDao().pendingCount(), db.inspectionDao().pendingCount(),
            db.caseDao().pendingCount(), db.auditDao().pendingCount(),
        ),
    ) { counts -> counts.sum() }

    /** Records the server would not take; a supervisor needs to look at them. */
    val conflictCount: Flow<Int> = combine(
        listOf(
            db.farmerDao().conflictCount(), db.plotDao().conflictCount(), db.visitDao().conflictCount(),
            db.harvestDao().conflictCount(), db.purchaseDao().conflictCount(), db.inspectionDao().conflictCount(),
            db.caseDao().conflictCount(), db.auditDao().conflictCount(),
        ),
    ) { counts -> counts.sum() }

    /**
     * Uploads everything pending (in rounds of up to [BATCH] records per table), then pulls
     * shared records and reference data. Returns true if WorkManager should retry later.
     */
    suspend fun syncOnce(): Boolean {
        val retryPush = pushAll()
        val outcome = _status.value.outcome
        // Pull only when the server answered the push (or there was nothing to push): a phone
        // that is offline, revoked or unconfigured would fail the pull the same way.
        if (outcome == SyncOutcome.SUCCESS || outcome == SyncOutcome.NOTHING_TO_SEND) {
            val retryPull = pullAll()
            return retryPush || retryPull
        }
        return retryPush
    }

    /**
     * Downloads farmers and plots for this phone's areas, the licence register and the Board's
     * reference data, page by page. Returns true if WorkManager should retry later.
     */
    suspend fun pullAll(): Boolean {
        repeat(MAX_ROUNDS) {
            val registerEtag = prefs.getString(KEY_REGISTER_ETAG, null)
            when (val page = api.pull(prefs.getString(KEY_CURSOR, null), registerEtag, reference.etag())) {
                PullResult.NotConfigured -> return false
                PullResult.Unauthorized -> { record(SyncOutcome.NOT_ENROLLED); return false }
                is PullResult.Failed -> return page.retryable
                is PullResult.Page -> {
                    applyPage(page)
                    if (!page.more) return false
                }
            }
        }
        return false
    }

    private suspend fun applyPage(page: PullResult.Page) {
        page.farmers.forEach { f ->
            if (PullMerge.shouldReplace(db.farmerDao().get(f.id)?.meta, f.meta)) db.farmerDao().upsert(f)
        }
        page.plots.forEach { p ->
            if (PullMerge.shouldReplace(db.plotDao().get(p.id)?.meta, p.meta)) db.plotDao().upsert(p)
        }
        page.register?.let { r ->
            db.registerDao().replaceAll(r.licences)
            prefs.edit().putString(KEY_REGISTER_ETAG, r.etag).apply()
        }
        page.reference?.let { r -> reference.replace(r.etag, r.body) }
        // Saved last, so a crash mid-page repeats the page rather than skipping it.
        page.cursor?.let { prefs.edit().putString(KEY_CURSOR, it).apply() }
    }

    /** Uploads everything pending. Returns true if WorkManager should retry later. */
    private suspend fun pushAll(): Boolean {
        var sentAnything = false
        repeat(MAX_ROUNDS) {
            val batch = nextBatch()
            if (batch.isEmpty) {
                record(if (sentAnything) SyncOutcome.SUCCESS else SyncOutcome.NOTHING_TO_SEND)
                return false
            }
            when (val result = api.push(batch)) {
                PushResult.NotConfigured -> { record(SyncOutcome.NOT_CONFIGURED); return false }
                PushResult.Unauthorized -> { record(SyncOutcome.NOT_ENROLLED); return false }
                is PushResult.Failed -> { record(SyncOutcome.FAILED); return result.retryable }
                is PushResult.Accepted -> {
                    applyResult(result)
                    sentAnything = true
                    // Nothing settled means the server answered but stored nothing we sent:
                    // stop rather than loop on the same batch.
                    if (result.records.isEmpty() && result.conflicts.isEmpty()) {
                        record(SyncOutcome.FAILED)
                        return true
                    }
                }
            }
        }
        record(SyncOutcome.SUCCESS) // more left; the next periodic run continues
        return false
    }

    private suspend fun nextBatch() = SyncBatch(
        farmers = db.farmerDao().pending(BATCH),
        plots = db.plotDao().pending(BATCH),
        visits = db.visitDao().pending(BATCH),
        harvests = db.harvestDao().pending(BATCH),
        purchases = db.purchaseDao().pending(BATCH),
        inspections = db.inspectionDao().pending(BATCH),
        cases = db.caseDao().pending(BATCH),
        audits = db.auditDao().pending(BATCH),
        officers = db.userDao().all(),
    )

    private suspend fun applyResult(result: PushResult.Accepted) {
        val now = clock()
        result.records.forEach { r ->
            when (r.table) {
                RecordTable.FARMER -> db.farmerDao().markSynced(r.id, r.version, now)
                RecordTable.PLOT -> db.plotDao().markSynced(r.id, r.version, now)
                RecordTable.VISIT -> db.visitDao().markSynced(r.id, r.version, now)
                RecordTable.HARVEST -> db.harvestDao().markSynced(r.id, r.version, now)
                RecordTable.PURCHASE -> db.purchaseDao().markSynced(r.id, r.version, now)
                RecordTable.INSPECTION -> db.inspectionDao().markSynced(r.id, r.version, now)
                RecordTable.CASE -> db.caseDao().markSynced(r.id, r.version, now)
                RecordTable.AUDIT -> db.auditDao().markSynced(r.id, r.version, now)
            }
        }
        result.conflicts.forEach { r ->
            when (r.table) {
                RecordTable.FARMER -> db.farmerDao().markConflict(r.id, r.version)
                RecordTable.PLOT -> db.plotDao().markConflict(r.id, r.version)
                RecordTable.VISIT -> db.visitDao().markConflict(r.id, r.version)
                RecordTable.HARVEST -> db.harvestDao().markConflict(r.id, r.version)
                RecordTable.PURCHASE -> db.purchaseDao().markConflict(r.id, r.version)
                RecordTable.INSPECTION -> db.inspectionDao().markConflict(r.id, r.version)
                RecordTable.CASE -> db.caseDao().markConflict(r.id, r.version)
                RecordTable.AUDIT -> db.auditDao().markConflict(r.id, r.version)
            }
        }
    }

    private fun record(outcome: SyncOutcome) {
        val now = clock()
        prefs.edit().putLong(KEY_AT, now).putString(KEY_OUTCOME, outcome.name).apply()
        _status.value = SyncStatusInfo(now, outcome)
    }

    private fun loadStatus(): SyncStatusInfo {
        val at = prefs.getLong(KEY_AT, 0L).takeIf { it > 0 }
        val outcome = prefs.getString(KEY_OUTCOME, null)
            ?.let { name -> SyncOutcome.entries.firstOrNull { it.name == name } } ?: SyncOutcome.NEVER
        return SyncStatusInfo(at, outcome)
    }

    private companion object {
        const val BATCH = 200
        const val MAX_ROUNDS = 20
        const val KEY_AT = "sync_last_attempt"
        const val KEY_OUTCOME = "sync_last_outcome"
        const val KEY_CURSOR = "pull_cursor"
        const val KEY_REGISTER_ETAG = "pull_register_etag"
    }
}
