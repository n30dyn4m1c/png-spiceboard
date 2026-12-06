package pg.spiceboard.field.data.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import pg.spiceboard.field.data.model.Visit

data class VisitWithFarmer(
    @Embedded val visit: Visit,
    @ColumnInfo(name = "farmer_name") val farmerName: String?,
)

@Dao
interface VisitDao {
    @Upsert
    suspend fun upsert(visit: Visit)

    @Query(
        """SELECT v.*, f.full_name AS farmer_name FROM visits v
           LEFT JOIN farmers f ON f.id = v.farmer_id
           WHERE v.deleted = 0 ORDER BY v.visit_date DESC, v.created_at DESC LIMIT :limit""",
    )
    fun recent(limit: Int): Flow<List<VisitWithFarmer>>

    @Query("SELECT * FROM visits WHERE farmer_id = :farmerId AND deleted = 0 ORDER BY visit_date DESC LIMIT 20")
    fun forFarmer(farmerId: String): Flow<List<Visit>>

    @Query("SELECT COUNT(*) FROM visits WHERE sync_status = 'PENDING'")
    fun pendingCount(): Flow<Int>

    @Query("SELECT * FROM visits WHERE sync_status = 'PENDING' LIMIT :limit")
    suspend fun pending(limit: Int): List<Visit>

    @Query("UPDATE visits SET sync_status = 'SYNCED', synced_at = :at WHERE id = :id AND version = :version")
    suspend fun markSynced(id: String, version: Int, at: Long): Int

    /** The server refused this version; it stays CONFLICT until edited again. */
    @Query("UPDATE visits SET sync_status = 'CONFLICT' WHERE id = :id AND version = :version")
    suspend fun markConflict(id: String, version: Int): Int

    @Query("SELECT COUNT(*) FROM visits WHERE sync_status = 'CONFLICT'")
    fun conflictCount(): Flow<Int>

    /** Raw '|'-joined lists (see Converters); split by the caller. */
    @Query("SELECT photos FROM visits WHERE photos != ''")
    suspend fun photoLists(): List<String>
}
