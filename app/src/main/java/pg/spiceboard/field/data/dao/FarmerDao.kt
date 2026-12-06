package pg.spiceboard.field.data.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import pg.spiceboard.field.data.model.Farmer

@Dao
interface FarmerDao {
    @Upsert
    suspend fun upsert(farmer: Farmer)

    @Query("SELECT * FROM farmers WHERE id = :id")
    suspend fun get(id: String): Farmer?

    @Query("SELECT * FROM farmers WHERE id = :id")
    fun observe(id: String): Flow<Farmer?>

    /** Simple LIKE search; fine for the few thousand farmers one phone will hold. */
    @Query(
        """SELECT * FROM farmers WHERE deleted = 0 AND (
               :q = '' OR full_name LIKE '%' || :q || '%' OR village LIKE '%' || :q || '%'
               OR group_name LIKE '%' || :q || '%' OR phone LIKE '%' || :q || '%')
           ORDER BY full_name COLLATE NOCASE LIMIT :limit""",
    )
    fun search(q: String, limit: Int): Flow<List<Farmer>>

    /** Used to warn about registering the same person twice. */
    @Query(
        """SELECT COUNT(*) FROM farmers WHERE deleted = 0 AND id != :excludeId
           AND full_name = :name COLLATE NOCASE AND village = :village COLLATE NOCASE""",
    )
    suspend fun countSameNameInVillage(name: String, village: String, excludeId: String): Int

    @Query("SELECT DISTINCT llg FROM farmers WHERE district = :district AND llg != '' ORDER BY llg LIMIT 50")
    suspend fun knownLlgs(district: String): List<String>

    @Query("SELECT DISTINCT village FROM farmers WHERE llg = :llg AND village != '' ORDER BY village LIMIT 50")
    suspend fun knownVillages(llg: String): List<String>

    @Query("SELECT COUNT(*) FROM farmers WHERE sync_status = 'PENDING'")
    fun pendingCount(): Flow<Int>

    @Query("SELECT * FROM farmers WHERE sync_status = 'PENDING' LIMIT :limit")
    suspend fun pending(limit: Int): List<Farmer>

    /** Only marks the row if nobody edited it while it was uploading. */
    @Query("UPDATE farmers SET sync_status = 'SYNCED', synced_at = :at WHERE id = :id AND version = :version")
    suspend fun markSynced(id: String, version: Int, at: Long): Int

    /** The server refused this version; it stays CONFLICT until edited again. */
    @Query("UPDATE farmers SET sync_status = 'CONFLICT' WHERE id = :id AND version = :version")
    suspend fun markConflict(id: String, version: Int): Int

    @Query("SELECT COUNT(*) FROM farmers WHERE sync_status = 'CONFLICT'")
    fun conflictCount(): Flow<Int>

    @Query("SELECT photo FROM farmers WHERE photo IS NOT NULL AND photo != ''")
    suspend fun photoNames(): List<String>
}
