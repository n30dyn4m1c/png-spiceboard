package pg.spiceboard.field.sync

import android.content.SharedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import pg.spiceboard.field.data.db.AppDatabase
import pg.spiceboard.field.data.model.Farmer
import pg.spiceboard.field.data.model.Harvest
import pg.spiceboard.field.data.model.InspectionLot
import pg.spiceboard.field.data.model.Plot
import pg.spiceboard.field.data.model.Purchase
import pg.spiceboard.field.data.model.Visit

/** Everything waiting to upload, in dependency order (farmers before plots, etc.). */
data class SyncBatch(
    val farmers: List<Farmer>,
    val plots: List<Plot>,
    val visits: List<Visit>,
    val harvests: List<Harvest>,
    val purchases: List<Purchase>,
    val inspections: List<InspectionLot>,
) {
    val isEmpty: Boolean
        get() = farmers.isEmpty() && plots.isEmpty() && visits.isEmpty() &&
            harvests.isEmpty() && purchases.isEmpty() && inspections.isEmpty()
}

enum class RecordTable { FARMER, PLOT, VISIT, HARVEST, PURCHASE, INSPECTION }

/** The server confirms exactly which (record, version) pairs it stored. */
data class AcceptedRecord(val table: RecordTable, val id: String, val version: Int)

sealed interface PushResult {
    data object NotConfigured : PushResult
    data class Accepted(val records: List<AcceptedRecord>) : PushResult
    data class Failed(val retryable: Boolean, val message: String) : PushResult
}

/**
 * The one place a real backend plugs in. Phase 1 ships [NoServerApi]; Phase 2 adds an
 * HTTPS implementation (e.g. Retrofit + JSON) against the Postgres/PostGIS API.
 * Users' PIN hashes are deliberately not part of [SyncBatch].
 */
interface RemoteApi {
    suspend fun push(batch: SyncBatch): PushResult
}

object NoServerApi : RemoteApi {
    override suspend fun push(batch: SyncBatch): PushResult = PushResult.NotConfigured
}

enum class SyncOutcome { NEVER, NOT_CONFIGURED, NOTHING_TO_SEND, SUCCESS, FAILED }

data class SyncStatusInfo(val lastAttemptAt: Long?, val outcome: SyncOutcome)

class SyncRepository(
    private val db: AppDatabase,
    private val api: RemoteApi,
    private val prefs: SharedPreferences,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _status = MutableStateFlow(loadStatus())
    val status: StateFlow<SyncStatusInfo> = _status

    /** Total records not yet uploaded, for the home screen. */
    val pendingCount: Flow<Int> = combine(
        listOf(
            db.farmerDao().pendingCount(), db.plotDao().pendingCount(), db.visitDao().pendingCount(),
            db.harvestDao().pendingCount(), db.purchaseDao().pendingCount(), db.inspectionDao().pendingCount(),
        ),
    ) { counts -> counts.sum() }

    /** One upload round. Returns true if WorkManager should retry later. */
    suspend fun syncOnce(): Boolean {
        val batch = SyncBatch(
            farmers = db.farmerDao().pending(BATCH),
            plots = db.plotDao().pending(BATCH),
            visits = db.visitDao().pending(BATCH),
            harvests = db.harvestDao().pending(BATCH),
            purchases = db.purchaseDao().pending(BATCH),
            inspections = db.inspectionDao().pending(BATCH),
        )
        if (batch.isEmpty) {
            record(SyncOutcome.NOTHING_TO_SEND)
            return false
        }
        return when (val result = api.push(batch)) {
            PushResult.NotConfigured -> { record(SyncOutcome.NOT_CONFIGURED); false }
            is PushResult.Failed -> { record(SyncOutcome.FAILED); result.retryable }
            is PushResult.Accepted -> {
                val now = clock()
                result.records.forEach { r ->
                    when (r.table) {
                        RecordTable.FARMER -> db.farmerDao().markSynced(r.id, r.version, now)
                        RecordTable.PLOT -> db.plotDao().markSynced(r.id, r.version, now)
                        RecordTable.VISIT -> db.visitDao().markSynced(r.id, r.version, now)
                        RecordTable.HARVEST -> db.harvestDao().markSynced(r.id, r.version, now)
                        RecordTable.PURCHASE -> db.purchaseDao().markSynced(r.id, r.version, now)
                        RecordTable.INSPECTION -> db.inspectionDao().markSynced(r.id, r.version, now)
                    }
                }
                record(SyncOutcome.SUCCESS)
                false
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
        const val KEY_AT = "sync_last_attempt"
        const val KEY_OUTCOME = "sync_last_outcome"
    }
}
