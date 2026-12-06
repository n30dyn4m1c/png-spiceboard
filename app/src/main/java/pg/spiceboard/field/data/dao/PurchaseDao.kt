package pg.spiceboard.field.data.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import pg.spiceboard.field.data.model.Purchase

@Dao
interface PurchaseDao {
    @Upsert
    suspend fun upsert(purchase: Purchase)

    @Query("SELECT * FROM purchases WHERE deleted = 0 ORDER BY purchase_date DESC, created_at DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<Purchase>>

    /** Prefills the buyer on the next purchase: officers usually log one buyer's day at a time. */
    @Query("SELECT buyer_name FROM purchases WHERE deleted = 0 ORDER BY created_at DESC LIMIT 1")
    suspend fun lastBuyerName(): String?

    @Query("SELECT COUNT(*) FROM purchases WHERE sync_status = 'PENDING'")
    fun pendingCount(): Flow<Int>

    @Query("SELECT * FROM purchases WHERE sync_status = 'PENDING' LIMIT :limit")
    suspend fun pending(limit: Int): List<Purchase>

    @Query("UPDATE purchases SET sync_status = 'SYNCED', synced_at = :at WHERE id = :id AND version = :version")
    suspend fun markSynced(id: String, version: Int, at: Long): Int

    /** The server refused this version; it stays CONFLICT until edited again. */
    @Query("UPDATE purchases SET sync_status = 'CONFLICT' WHERE id = :id AND version = :version")
    suspend fun markConflict(id: String, version: Int): Int

    @Query("SELECT COUNT(*) FROM purchases WHERE sync_status = 'CONFLICT'")
    fun conflictCount(): Flow<Int>

    @Query("SELECT receipt_photo FROM purchases WHERE receipt_photo IS NOT NULL AND receipt_photo != ''")
    suspend fun photoNames(): List<String>
}
