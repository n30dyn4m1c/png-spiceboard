package pg.spiceboard.field.data.model

import androidx.room.ColumnInfo
import pg.spiceboard.field.domain.SyncStatus

/**
 * Audit and sync columns shared by every table (embedded, so each table gets them as
 * ordinary columns).
 *
 * Sync design, in short:
 *  - IDs are random UUIDs made on the phone, so records never need renumbering on upload.
 *  - Any local change sets [syncStatus] = PENDING and bumps [version].
 *  - The uploader marks a record SYNCED only if its version has not changed since it was
 *    read (see the DAOs' markSynced), so an edit made during an upload is never lost.
 *  - Deletes are soft ([deleted]) so the server can learn about them.
 */
data class RecordMeta(
    @ColumnInfo(name = "created_by") val createdBy: String,
    @ColumnInfo(name = "device_id") val deviceId: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "updated_by") val updatedBy: String,
    @ColumnInfo(name = "sync_status") val syncStatus: SyncStatus = SyncStatus.PENDING,
    @ColumnInfo(name = "version") val version: Int = 1,
    @ColumnInfo(name = "synced_at") val syncedAt: Long? = null,
    @ColumnInfo(name = "deleted") val deleted: Boolean = false,
) {
    fun touched(byUserId: String, now: Long): RecordMeta = copy(
        updatedAt = now,
        updatedBy = byUserId,
        version = version + 1,
        syncStatus = SyncStatus.PENDING,
    )
}
