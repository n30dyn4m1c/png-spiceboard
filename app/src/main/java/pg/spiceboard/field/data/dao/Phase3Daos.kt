package pg.spiceboard.field.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import pg.spiceboard.field.data.model.ComplianceCase
import pg.spiceboard.field.data.model.ReferenceRow
import pg.spiceboard.field.data.model.SiteAudit
import pg.spiceboard.field.data.model.RegisterLicence
import pg.spiceboard.field.data.model.UploadedPhoto

@Dao
interface CaseDao {
    @Upsert
    suspend fun upsert(item: ComplianceCase)

    @Query("SELECT * FROM compliance_cases WHERE deleted = 0 ORDER BY case_date DESC, created_at DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<ComplianceCase>>

    @Query("SELECT COUNT(*) FROM compliance_cases WHERE sync_status = 'PENDING'")
    fun pendingCount(): Flow<Int>

    @Query("SELECT * FROM compliance_cases WHERE sync_status = 'PENDING' LIMIT :limit")
    suspend fun pending(limit: Int): List<ComplianceCase>

    @Query("UPDATE compliance_cases SET sync_status = 'SYNCED', synced_at = :at WHERE id = :id AND version = :version")
    suspend fun markSynced(id: String, version: Int, at: Long): Int

    @Query("UPDATE compliance_cases SET sync_status = 'CONFLICT' WHERE id = :id AND version = :version")
    suspend fun markConflict(id: String, version: Int): Int

    @Query("SELECT COUNT(*) FROM compliance_cases WHERE sync_status = 'CONFLICT'")
    fun conflictCount(): Flow<Int>

    @Query("SELECT photos FROM compliance_cases WHERE photos != ''")
    suspend fun photoLists(): List<String>
}

@Dao
interface RegisterDao {
    @Query("DELETE FROM register_licences")
    suspend fun clear()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rows: List<RegisterLicence>)

    /** Swaps in the server's register in one transaction, so a lookup never sees half of it. */
    @Transaction
    suspend fun replaceAll(rows: List<RegisterLicence>) {
        clear()
        insertAll(rows)
    }

    @Query("SELECT * FROM register_licences WHERE licence_key = :key")
    suspend fun byKey(key: String): RegisterLicence?

    @Query(
        """SELECT * FROM register_licences WHERE :q = '' OR licence_key LIKE '%' || :key || '%'
           OR business_name LIKE '%' || :q || '%' ORDER BY business_name COLLATE NOCASE, licence_no LIMIT 100""",
    )
    fun search(q: String, key: String): Flow<List<RegisterLicence>>

    @Query("SELECT COUNT(*) FROM register_licences")
    fun count(): Flow<Int>
}

@Dao
interface PhotoUploadDao {
    @Query("SELECT name FROM uploaded_photos")
    suspend fun uploadedNames(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun markUploaded(photo: UploadedPhoto)

    @Query("SELECT COUNT(*) FROM uploaded_photos")
    fun uploadedCount(): Flow<Int>
}

@Dao
interface ReferenceDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(row: ReferenceRow)

    @Query("SELECT * FROM reference_data WHERE kind = :kind")
    suspend fun get(kind: String): ReferenceRow?

    @Query("SELECT * FROM reference_data WHERE kind = :kind")
    fun observe(kind: String): Flow<ReferenceRow?>
}

@Dao
interface AuditDao {
    @Upsert
    suspend fun upsert(audit: SiteAudit)

    @Query("SELECT * FROM site_audits WHERE deleted = 0 ORDER BY audit_date DESC, created_at DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<SiteAudit>>

    @Query("SELECT COUNT(*) FROM site_audits WHERE sync_status = 'PENDING'")
    fun pendingCount(): Flow<Int>

    @Query("SELECT * FROM site_audits WHERE sync_status = 'PENDING' LIMIT :limit")
    suspend fun pending(limit: Int): List<SiteAudit>

    @Query("UPDATE site_audits SET sync_status = 'SYNCED', synced_at = :at WHERE id = :id AND version = :version")
    suspend fun markSynced(id: String, version: Int, at: Long): Int

    @Query("UPDATE site_audits SET sync_status = 'CONFLICT' WHERE id = :id AND version = :version")
    suspend fun markConflict(id: String, version: Int): Int

    @Query("SELECT COUNT(*) FROM site_audits WHERE sync_status = 'CONFLICT'")
    fun conflictCount(): Flow<Int>

    @Query("SELECT photos FROM site_audits WHERE photos != ''")
    suspend fun photoLists(): List<String>
}
