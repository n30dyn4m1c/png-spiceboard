package pg.spiceboard.field.data.model

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import pg.spiceboard.field.domain.AgeBand
import pg.spiceboard.field.domain.AreaSource
import pg.spiceboard.field.domain.BeanColour
import pg.spiceboard.field.domain.Commodity
import pg.spiceboard.field.domain.Gender
import pg.spiceboard.field.domain.GeoPoint
import pg.spiceboard.field.domain.ProductForm
import pg.spiceboard.field.domain.QualityGrade
import pg.spiceboard.field.domain.SellerType
import pg.spiceboard.field.domain.UserRole
import pg.spiceboard.field.domain.VisitType

/*
 * Notes on the schema:
 *  - No SQL FOREIGN KEY constraints, only indexes. With offline sync, records arrive from
 *    the server in any order (a plot before its farmer), and FK constraints would reject
 *    them. Integrity is enforced in the app and on the server instead.
 *  - Photos are stored as file names under filesDir/photos, never as blobs: blobs bloat
 *    the encrypted DB and every query that touches the row.
 *  - Money is in toea (Long). GPS is lat/lng in WGS84 decimal degrees plus accuracy in metres.
 */

@Entity(tableName = "users", indices = [Index("sync_status")])
data class User(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    val role: UserRole,
    /** Local only: never upload this. See PinHasher. */
    @ColumnInfo(name = "pin_hash") val pinHash: String,
    val active: Boolean = true,
    @Embedded val meta: RecordMeta,
)

@Entity(
    tableName = "farmers",
    indices = [Index("sync_status"), Index("full_name"), Index("village"), Index("district")],
)
data class Farmer(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "full_name") val fullName: String,
    val gender: Gender,
    @ColumnInfo(name = "birth_year") val birthYear: Int?,
    /** Filled from birth year when known, otherwise chosen directly. */
    @ColumnInfo(name = "age_band") val ageBand: AgeBand?,
    val phone: String?,
    val province: String,
    val district: String,
    val llg: String,
    val village: String,
    @ColumnInfo(name = "group_name") val groupName: String?,
    @ColumnInfo(name = "photo") val photo: String?,
    @ColumnInfo(name = "consent_given") val consentGiven: Boolean,
    @ColumnInfo(name = "consent_at") val consentAt: Long?,
    val notes: String?,
    @Embedded val meta: RecordMeta,
)

@Entity(tableName = "plots", indices = [Index("sync_status"), Index("farmer_id")])
data class Plot(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "farmer_id") val farmerId: String,
    val name: String,
    val commodity: Commodity,
    val variety: String?,
    @ColumnInfo(name = "area_ha") val areaHa: Double?,
    @ColumnInfo(name = "area_source") val areaSource: AreaSource?,
    @ColumnInfo(name = "vine_count") val vineCount: Int?,
    @ColumnInfo(name = "planting_year") val plantingYear: Int?,
    val latitude: Double?,
    val longitude: Double?,
    @ColumnInfo(name = "gps_accuracy_m") val gpsAccuracyM: Float?,
    /** Walked boundary corners; empty when only a pin was taken. */
    val boundary: List<GeoPoint>,
    val notes: String?,
    @Embedded val meta: RecordMeta,
)

@Entity(
    tableName = "visits",
    indices = [Index("sync_status"), Index("farmer_id"), Index("visit_date")],
)
data class Visit(
    @PrimaryKey val id: String,
    /** Null for a group training not tied to one farmer. */
    @ColumnInfo(name = "farmer_id") val farmerId: String?,
    @ColumnInfo(name = "plot_id") val plotId: String?,
    @ColumnInfo(name = "visit_type") val visitType: VisitType,
    @ColumnInfo(name = "visit_date") val visitDate: Long,
    /** ExtensionTopic codes. */
    val topics: List<String>,
    val advice: String?,
    @ColumnInfo(name = "pests_observed") val pestsObserved: String?,
    @ColumnInfo(name = "group_name") val groupName: String?,
    @ColumnInfo(name = "attendees_total") val attendeesTotal: Int?,
    @ColumnInfo(name = "attendees_female") val attendeesFemale: Int?,
    val photos: List<String>,
    val latitude: Double?,
    val longitude: Double?,
    @ColumnInfo(name = "gps_accuracy_m") val gpsAccuracyM: Float?,
    val notes: String?,
    @Embedded val meta: RecordMeta,
)

@Entity(
    tableName = "harvests",
    indices = [Index("sync_status"), Index("farmer_id"), Index("harvest_date")],
)
data class Harvest(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "farmer_id") val farmerId: String,
    @ColumnInfo(name = "plot_id") val plotId: String?,
    @ColumnInfo(name = "harvest_date") val harvestDate: Long,
    val commodity: Commodity,
    val form: ProductForm,
    @ColumnInfo(name = "quantity_kg") val quantityKg: Double,
    val notes: String?,
    @Embedded val meta: RecordMeta,
)

@Entity(
    tableName = "purchases",
    indices = [Index("sync_status"), Index("farmer_id"), Index("purchase_date")],
)
data class Purchase(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "seller_type") val sellerType: SellerType,
    @ColumnInfo(name = "farmer_id") val farmerId: String?,
    /** Denormalised so the record still reads correctly if the farmer is later edited. */
    @ColumnInfo(name = "seller_name") val sellerName: String,
    @ColumnInfo(name = "buyer_name") val buyerName: String,
    @ColumnInfo(name = "buyer_licence_no") val buyerLicenceNo: String?,
    @ColumnInfo(name = "purchase_date") val purchaseDate: Long,
    val commodity: Commodity,
    val form: ProductForm,
    val grade: QualityGrade?,
    @ColumnInfo(name = "quantity_kg") val quantityKg: Double,
    @ColumnInfo(name = "price_per_kg_toea") val pricePerKgToea: Long,
    @ColumnInfo(name = "total_toea") val totalToea: Long,
    @ColumnInfo(name = "location_name") val locationName: String?,
    val latitude: Double?,
    val longitude: Double?,
    @ColumnInfo(name = "gps_accuracy_m") val gpsAccuracyM: Float?,
    @ColumnInfo(name = "receipt_photo") val receiptPhoto: String?,
    val notes: String?,
    @Embedded val meta: RecordMeta,
)

@Entity(
    tableName = "inspection_lots",
    indices = [
        Index("sync_status"), Index("farmer_id"), Index("inspection_date"),
        Index(value = ["lot_code"], unique = true),
    ],
)
data class InspectionLot(
    @PrimaryKey val id: String,
    /** QR-ready human code, see LotCodes. */
    @ColumnInfo(name = "lot_code") val lotCode: String,
    @ColumnInfo(name = "farmer_id") val farmerId: String?,
    /** Reserved: link to the purchase this lot came from (not set by the Phase 1 UI). */
    @ColumnInfo(name = "purchase_id") val purchaseId: String?,
    @ColumnInfo(name = "seller_name") val sellerName: String?,
    @ColumnInfo(name = "inspection_date") val inspectionDate: Long,
    val commodity: Commodity,
    val form: ProductForm,
    @ColumnInfo(name = "weight_kg") val weightKg: Double?,
    @ColumnInfo(name = "bean_length_cm") val beanLengthCm: Double?,
    val colour: BeanColour?,
    @ColumnInfo(name = "moisture_pct") val moisturePct: Double?,
    @ColumnInfo(name = "split_pct") val splitPct: Double?,
    @ColumnInfo(name = "mould_present") val mouldPresent: Boolean,
    /** What the app suggested; kept to audit overrides and to tune the thresholds. */
    @ColumnInfo(name = "suggested_grade") val suggestedGrade: QualityGrade?,
    val grade: QualityGrade,
    val photos: List<String>,
    val latitude: Double?,
    val longitude: Double?,
    @ColumnInfo(name = "gps_accuracy_m") val gpsAccuracyM: Float?,
    val notes: String?,
    @Embedded val meta: RecordMeta,
    /** Generic (non-vanilla) grading, database version 2: foreign matter and defective share, in %. */
    @ColumnInfo(name = "foreign_matter_pct") val foreignMatterPct: Double? = null,
    @ColumnInfo(name = "defects_pct") val defectsPct: Double? = null,
)
