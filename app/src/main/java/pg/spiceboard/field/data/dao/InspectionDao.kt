package pg.spiceboard.field.data.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import pg.spiceboard.field.data.model.InspectionLot

@Dao
interface InspectionDao {
    @Upsert
    suspend fun upsert(lot: InspectionLot)

    @Query("SELECT * FROM inspection_lots WHERE deleted = 0 ORDER BY inspection_date DESC, created_at DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<InspectionLot>>

    @Query("SELECT COUNT(*) FROM inspection_lots WHERE lot_code = :code")
    suspend fun countWithCode(code: String): Int

    @Query("SELECT COUNT(*) FROM inspection_lots WHERE sync_status = 'PENDING'")
    fun pendingCount(): Flow<Int>

    @Query("SELECT * FROM inspection_lots WHERE sync_status = 'PENDING' LIMIT :limit")
    suspend fun pending(limit: Int): List<InspectionLot>

    @Query("UPDATE inspection_lots SET sync_status = 'SYNCED', synced_at = :at WHERE id = :id AND version = :version")
    suspend fun markSynced(id: String, version: Int, at: Long): Int

    /** The server refused this version; it stays CONFLICT until edited again. */
    @Query("UPDATE inspection_lots SET sync_status = 'CONFLICT' WHERE id = :id AND version = :version")
    suspend fun markConflict(id: String, version: Int): Int

    @Query("SELECT COUNT(*) FROM inspection_lots WHERE sync_status = 'CONFLICT'")
    fun conflictCount(): Flow<Int>

    /** Raw '|'-joined photo lists; split by the caller. */
    @Query("SELECT photos FROM inspection_lots WHERE photos != ''")
    suspend fun photoLists(): List<String>
}
