package pg.spiceboard.field.data.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import pg.spiceboard.field.data.model.Harvest

data class HarvestWithFarmer(
    @Embedded val harvest: Harvest,
    @ColumnInfo(name = "farmer_name") val farmerName: String?,
)

@Dao
interface HarvestDao {
    @Upsert
    suspend fun upsert(harvest: Harvest)

    @Query(
        """SELECT h.*, f.full_name AS farmer_name FROM harvests h
           LEFT JOIN farmers f ON f.id = h.farmer_id
           WHERE h.deleted = 0 ORDER BY h.harvest_date DESC, h.created_at DESC LIMIT :limit""",
    )
    fun recent(limit: Int): Flow<List<HarvestWithFarmer>>

    @Query("SELECT COUNT(*) FROM harvests WHERE sync_status = 'PENDING'")
    fun pendingCount(): Flow<Int>

    @Query("SELECT * FROM harvests WHERE sync_status = 'PENDING' LIMIT :limit")
    suspend fun pending(limit: Int): List<Harvest>

    @Query("UPDATE harvests SET sync_status = 'SYNCED', synced_at = :at WHERE id = :id AND version = :version")
    suspend fun markSynced(id: String, version: Int, at: Long): Int

    /** The server refused this version; it stays CONFLICT until edited again. */
    @Query("UPDATE harvests SET sync_status = 'CONFLICT' WHERE id = :id AND version = :version")
    suspend fun markConflict(id: String, version: Int): Int

    @Query("SELECT COUNT(*) FROM harvests WHERE sync_status = 'CONFLICT'")
    fun conflictCount(): Flow<Int>
}
