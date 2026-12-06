package pg.spiceboard.field.data.model

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import pg.spiceboard.field.domain.CaseType
import pg.spiceboard.field.domain.Commodity

/*
 * Tables added in database version 2 (Phase 3). Any change here needs a new Migration in
 * AppDatabase: the CREATE TABLE statements there must match these classes exactly.
 */

/** An officer's report of a possible breach: unlicensed buying, tampered beans, border trade... */
@Entity(tableName = "compliance_cases", indices = [Index("sync_status"), Index("case_date")])
data class ComplianceCase(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "case_date") val caseDate: Long,
    @ColumnInfo(name = "case_type") val caseType: CaseType,
    @ColumnInfo(name = "business_name") val businessName: String?,
    @ColumnInfo(name = "licence_no") val licenceNo: String?,
    @ColumnInfo(name = "people_involved") val peopleInvolved: String?,
    val commodity: Commodity?,
    @ColumnInfo(name = "quantity_kg") val quantityKg: Double?,
    val description: String,
    @ColumnInfo(name = "action_taken") val actionTaken: String?,
    val photos: List<String>,
    @ColumnInfo(name = "location_name") val locationName: String?,
    val latitude: Double?,
    val longitude: Double?,
    @ColumnInfo(name = "gps_accuracy_m") val gpsAccuracyM: Float?,
    @Embedded val meta: RecordMeta,
)

/**
 * The phone's copy of the Board's licence register, replaced whole whenever the server's copy
 * changes. Read-only on the phone. [licenceKey] is LicenceCheck.normalise(licenceNo).
 */
@Entity(tableName = "register_licences", indices = [Index("business_name")])
data class RegisterLicence(
    @PrimaryKey @ColumnInfo(name = "licence_key") val licenceKey: String,
    @ColumnInfo(name = "licence_no") val licenceNo: String,
    @ColumnInfo(name = "licence_type") val licenceType: String,
    val status: String,
    val commodities: List<String>,
    @ColumnInfo(name = "issued_on") val issuedOn: String?,
    @ColumnInfo(name = "expires_on") val expiresOn: String?,
    @ColumnInfo(name = "business_name") val businessName: String,
    val province: String?,
    val district: String?,
)

/** Photos the server has confirmed it holds in full, so they are never sent twice. */
@Entity(tableName = "uploaded_photos")
data class UploadedPhoto(
    @PrimaryKey val name: String,
    @ColumnInfo(name = "uploaded_at") val uploadedAt: Long,
)
