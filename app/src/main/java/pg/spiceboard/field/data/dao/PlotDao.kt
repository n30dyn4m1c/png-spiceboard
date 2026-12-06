package pg.spiceboard.field.data.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import pg.spiceboard.field.data.model.Plot

@Dao
interface PlotDao {
    @Upsert
    suspend fun upsert(plot: Plot)

    @Query("SELECT * FROM plots WHERE id = :id")
    suspend fun get(id: String): Plot?

    @Query("SELECT * FROM plots WHERE farmer_id = :farmerId AND deleted = 0 ORDER BY name COLLATE NOCASE")
    fun forFarmer(farmerId: String): Flow<List<Plot>>

    @Query("SELECT COUNT(*) FROM plots WHERE farmer_id = :farmerId AND deleted = 0")
    suspend fun countForFarmer(farmerId: String): Int

    @Query("SELECT COUNT(*) FROM plots WHERE sync_status = 'PENDING'")
    fun pendingCount(): Flow<Int>

    @Query("SELECT * FROM plots WHERE sync_status = 'PENDING' LIMIT :limit")
    suspend fun pending(limit: Int): List<Plot>

    @Query("UPDATE plots SET sync_status = 'SYNCED', synced_at = :at WHERE id = :id AND version = :version")
    suspend fun markSynced(id: String, version: Int, at: Long): Int

    /** The server refused this version; it stays CONFLICT until edited again. */
    @Query("UPDATE plots SET sync_status = 'CONFLICT' WHERE id = :id AND version = :version")
    suspend fun markConflict(id: String, version: Int): Int

    @Query("SELECT COUNT(*) FROM plots WHERE sync_status = 'CONFLICT'")
    fun conflictCount(): Flow<Int>
}
