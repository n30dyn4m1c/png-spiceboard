package pg.spiceboard.field.sync

import org.json.JSONArray
import org.json.JSONObject
import pg.spiceboard.field.data.model.ComplianceCase
import pg.spiceboard.field.data.model.Farmer
import pg.spiceboard.field.data.model.Harvest
import pg.spiceboard.field.data.model.InspectionLot
import pg.spiceboard.field.data.model.Plot
import pg.spiceboard.field.data.model.Purchase
import pg.spiceboard.field.data.model.RecordMeta
import pg.spiceboard.field.data.model.User
import pg.spiceboard.field.data.model.RegisterLicence
import pg.spiceboard.field.data.model.SiteAudit
import pg.spiceboard.field.data.model.Visit
import pg.spiceboard.field.domain.AgeBand
import pg.spiceboard.field.domain.AreaSource
import pg.spiceboard.field.domain.Commodity
import pg.spiceboard.field.domain.Gender
import pg.spiceboard.field.domain.GeoPoint
import pg.spiceboard.field.domain.LicenceCheck
import pg.spiceboard.field.domain.SyncStatus
import pg.spiceboard.field.sync.ReferenceJson.dbl
import pg.spiceboard.field.sync.ReferenceJson.enum
import pg.spiceboard.field.sync.ReferenceJson.lng
import pg.spiceboard.field.sync.ReferenceJson.objects
import pg.spiceboard.field.sync.ReferenceJson.str

/**
 * JSON wire format for POST /api/v1/sync/push (see backend/app/schemas.py).
 *
 * Keys are the Room column names, times are epoch milliseconds, enums are sent by name.
 * Uses org.json, which ships with Android, so the app gains no dependency for it.
 */
object SyncJson {
    const val SCHEMA_VERSION = 1

    /** Wire key for each table; the server answers with the same keys. */
    val tableKeys: Map<RecordTable, String> = mapOf(
        RecordTable.FARMER to "farmers",
        RecordTable.PLOT to "plots",
        RecordTable.VISIT to "visits",
        RecordTable.HARVEST to "harvests",
        RecordTable.PURCHASE to "purchases",
        RecordTable.INSPECTION to "inspections",
        RecordTable.CASE to "compliance_cases",
        RecordTable.AUDIT to "site_audits",
    )
    private val tablesByKey = tableKeys.entries.associate { (k, v) -> v to k }

    fun encode(batch: SyncBatch): JSONObject = JSONObject().apply {
        put("schema_version", SCHEMA_VERSION)
        put("officers", JSONArray(batch.officers.map(::officer)))
        put("farmers", JSONArray(batch.farmers.map(::farmer)))
        put("plots", JSONArray(batch.plots.map(::plot)))
        put("visits", JSONArray(batch.visits.map(::visit)))
        put("harvests", JSONArray(batch.harvests.map(::harvest)))
        put("purchases", JSONArray(batch.purchases.map(::purchase)))
        put("inspections", JSONArray(batch.inspections.map(::inspection)))
        put("compliance_cases", JSONArray(batch.cases.map(::complianceCase)))
        put("site_audits", JSONArray(batch.audits.map(::siteAudit)))
    }

    /** Parses the server's {"accepted": [...], "conflicts": [...]} answer. */
    fun decodePushResponse(body: String): PushResult.Accepted {
        val json = JSONObject(body)
        return PushResult.Accepted(
            records = records(json.optJSONArray("accepted")),
            conflicts = records(json.optJSONArray("conflicts")),
        )
    }

    private fun records(array: JSONArray?): List<AcceptedRecord> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val table = tablesByKey[o.optString("table")] ?: return@mapNotNull null
            val id = o.optString("id").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            if (!o.has("version")) return@mapNotNull null
            AcceptedRecord(table, id, o.getInt("version"))
        }
    }

    // ---------------------------------------------------------------- records

    /** Officer name and role only. The PIN hash never leaves the phone. */
    private fun officer(u: User) = JSONObject().apply {
        put("id", u.id)
        put("display_name", u.displayName)
        put("role", u.role.name)
        put("active", u.active && !u.meta.deleted)
    }

    private fun base(id: String, m: RecordMeta) = JSONObject().apply {
        put("id", id)
        put("created_by", m.createdBy)
        put("device_id", m.deviceId)
        put("created_at", m.createdAt)
        put("updated_at", m.updatedAt)
        put("updated_by", m.updatedBy)
        put("version", m.version)
        put("deleted", m.deleted)
    }

    private fun JSONObject.putOrNull(name: String, value: Any?) = put(name, value ?: JSONObject.NULL)

    private fun JSONObject.location(lat: Double?, lng: Double?, accuracy: Float?) {
        putOrNull("latitude", lat)
        putOrNull("longitude", lng)
        putOrNull("gps_accuracy_m", accuracy?.toDouble())
    }

    private fun farmer(f: Farmer) = base(f.id, f.meta).apply {
        put("full_name", f.fullName)
        put("gender", f.gender.name)
        putOrNull("birth_year", f.birthYear)
        putOrNull("age_band", f.ageBand?.name)
        putOrNull("phone", f.phone)
        put("province", f.province)
        put("district", f.district)
        put("llg", f.llg)
        put("village", f.village)
        putOrNull("group_name", f.groupName)
        putOrNull("photo", f.photo)
        put("consent_given", f.consentGiven)
        putOrNull("consent_at", f.consentAt)
        putOrNull("notes", f.notes)
    }

    private fun plot(p: Plot) = base(p.id, p.meta).apply {
        put("farmer_id", p.farmerId)
        put("name", p.name)
        put("commodity", p.commodity.name)
        putOrNull("variety", p.variety)
        putOrNull("area_ha", p.areaHa)
        putOrNull("area_source", p.areaSource?.name)
        putOrNull("vine_count", p.vineCount)
        putOrNull("planting_year", p.plantingYear)
        location(p.latitude, p.longitude, p.gpsAccuracyM)
        put("boundary", JSONArray(p.boundary.map { JSONObject().put("lat", it.lat).put("lng", it.lng) }))
        putOrNull("notes", p.notes)
    }

    private fun visit(v: Visit) = base(v.id, v.meta).apply {
        putOrNull("farmer_id", v.farmerId)
        putOrNull("plot_id", v.plotId)
        put("visit_type", v.visitType.name)
        put("visit_date", v.visitDate)
        put("topics", JSONArray(v.topics))
        putOrNull("advice", v.advice)
        putOrNull("pests_observed", v.pestsObserved)
        putOrNull("group_name", v.groupName)
        putOrNull("attendees_total", v.attendeesTotal)
        putOrNull("attendees_female", v.attendeesFemale)
        put("photos", JSONArray(v.photos))
        location(v.latitude, v.longitude, v.gpsAccuracyM)
        putOrNull("notes", v.notes)
    }

    private fun harvest(h: Harvest) = base(h.id, h.meta).apply {
        put("farmer_id", h.farmerId)
        putOrNull("plot_id", h.plotId)
        put("harvest_date", h.harvestDate)
        put("commodity", h.commodity.name)
        put("form", h.form.name)
        put("quantity_kg", h.quantityKg)
        putOrNull("notes", h.notes)
    }

    private fun purchase(p: Purchase) = base(p.id, p.meta).apply {
        put("seller_type", p.sellerType.name)
        putOrNull("farmer_id", p.farmerId)
        put("seller_name", p.sellerName)
        put("buyer_name", p.buyerName)
        putOrNull("buyer_licence_no", p.buyerLicenceNo)
        put("purchase_date", p.purchaseDate)
        put("commodity", p.commodity.name)
        put("form", p.form.name)
        putOrNull("grade", p.grade?.name)
        put("quantity_kg", p.quantityKg)
        put("price_per_kg_toea", p.pricePerKgToea)
        put("total_toea", p.totalToea)
        putOrNull("location_name", p.locationName)
        location(p.latitude, p.longitude, p.gpsAccuracyM)
        putOrNull("receipt_photo", p.receiptPhoto)
        putOrNull("notes", p.notes)
    }

    private fun inspection(i: InspectionLot) = base(i.id, i.meta).apply {
        put("lot_code", i.lotCode)
        putOrNull("farmer_id", i.farmerId)
        putOrNull("purchase_id", i.purchaseId)
        putOrNull("seller_name", i.sellerName)
        put("inspection_date", i.inspectionDate)
        put("commodity", i.commodity.name)
        put("form", i.form.name)
        putOrNull("weight_kg", i.weightKg)
        putOrNull("bean_length_cm", i.beanLengthCm)
        putOrNull("colour", i.colour?.name)
        putOrNull("moisture_pct", i.moisturePct)
        putOrNull("split_pct", i.splitPct)
        putOrNull("foreign_matter_pct", i.foreignMatterPct)
        putOrNull("defects_pct", i.defectsPct)
        put("mould_present", i.mouldPresent)
        putOrNull("suggested_grade", i.suggestedGrade?.name)
        put("grade", i.grade.name)
        put("photos", JSONArray(i.photos))
        location(i.latitude, i.longitude, i.gpsAccuracyM)
        putOrNull("notes", i.notes)
    }

    private fun complianceCase(c: ComplianceCase) = base(c.id, c.meta).apply {
        put("case_date", c.caseDate)
        put("case_type", c.caseType.name)
        putOrNull("business_name", c.businessName)
        putOrNull("licence_no", c.licenceNo)
        putOrNull("people_involved", c.peopleInvolved)
        putOrNull("commodity", c.commodity?.name)
        putOrNull("quantity_kg", c.quantityKg)
        put("description", c.description)
        putOrNull("action_taken", c.actionTaken)
        put("photos", JSONArray(c.photos))
        putOrNull("location_name", c.locationName)
        location(c.latitude, c.longitude, c.gpsAccuracyM)
    }

    private fun siteAudit(a: SiteAudit) = base(a.id, a.meta).apply {
        put("audit_date", a.auditDate)
        put("business_name", a.businessName)
        putOrNull("licence_no", a.licenceNo)
        put("stage", a.stage.name)
        putOrNull("commodity", a.commodity?.name)
        put("failed_checks", JSONArray(a.failedChecks))
        put("outcome", a.outcome.name)
        putOrNull("findings", a.findings)
        putOrNull("corrective_action", a.correctiveAction)
        putOrNull("follow_up_date", a.followUpDate)
        put("lot_codes", JSONArray(a.lotCodes))
        putOrNull("case_id", a.caseId)
        put("photos", JSONArray(a.photos))
        putOrNull("location_name", a.locationName)
        location(a.latitude, a.longitude, a.gpsAccuracyM)
    }

    // ---------------------------------------------------------------- pull (GET /api/v1/sync/pull)

    /** Parses one page of the pull answer. Records that do not parse are skipped, not fatal. */
    fun decodePullResponse(body: String, now: Long): PullResult.Page {
        val json = JSONObject(body)
        val register = json.optJSONObject("register")?.let { r ->
            RegisterSnapshot(r.getString("etag"), r.optJSONArray("licences").objects().mapNotNull(::registerLicence))
        }
        val reference = json.optJSONObject("reference")?.let { r -> ReferenceSnapshot(r.getString("etag"), r.toString()) }
        return PullResult.Page(
            farmers = json.optJSONArray("farmers").objects().mapNotNull { runCatching { decodeFarmer(it, now) }.getOrNull() },
            plots = json.optJSONArray("plots").objects().mapNotNull { runCatching { decodePlot(it, now) }.getOrNull() },
            register = register,
            reference = reference,
            cursor = json.str("cursor"),
            more = json.optBoolean("more", false),
        )
    }

    /** A record from the server is stored as SYNCED: it is the server's copy. */
    private fun decodeMeta(o: JSONObject, now: Long) = RecordMeta(
        createdBy = o.getString("created_by"),
        deviceId = o.getString("device_id"),
        createdAt = o.getLong("created_at"),
        updatedAt = o.getLong("updated_at"),
        updatedBy = o.getString("updated_by"),
        syncStatus = SyncStatus.SYNCED,
        version = o.getInt("version"),
        syncedAt = now,
        deleted = o.optBoolean("deleted", false),
    )

    fun decodeFarmer(o: JSONObject, now: Long) = Farmer(
        id = o.getString("id"),
        fullName = o.getString("full_name"),
        gender = o.enum<Gender>("gender") ?: Gender.NOT_STATED,
        birthYear = o.lng("birth_year")?.toInt(),
        ageBand = o.enum<AgeBand>("age_band"),
        phone = o.str("phone"),
        province = o.getString("province"),
        district = o.getString("district"),
        llg = o.optString("llg"),
        village = o.optString("village"),
        groupName = o.str("group_name"),
        photo = o.str("photo"),
        consentGiven = o.getBoolean("consent_given"),
        consentAt = o.lng("consent_at"),
        notes = o.str("notes"),
        meta = decodeMeta(o, now),
    )

    fun decodePlot(o: JSONObject, now: Long) = Plot(
        id = o.getString("id"),
        farmerId = o.getString("farmer_id"),
        name = o.getString("name"),
        // A code this app version does not know is kept readable as OTHER.
        commodity = Commodity.fromCode(o.str("commodity")) ?: Commodity.OTHER,
        variety = o.str("variety"),
        areaHa = o.dbl("area_ha"),
        areaSource = o.enum<AreaSource>("area_source"),
        vineCount = o.lng("vine_count")?.toInt(),
        plantingYear = o.lng("planting_year")?.toInt(),
        latitude = o.dbl("latitude"),
        longitude = o.dbl("longitude"),
        gpsAccuracyM = o.dbl("gps_accuracy_m")?.toFloat(),
        boundary = o.optJSONArray("boundary").objects().map { GeoPoint(it.getDouble("lat"), it.getDouble("lng")) },
        notes = o.str("notes"),
        meta = decodeMeta(o, now),
    )

    private fun registerLicence(o: JSONObject): RegisterLicence? {
        val no = o.str("licence_no") ?: return null
        val crops = o.optJSONArray("commodities")
        return RegisterLicence(
            licenceKey = LicenceCheck.normalise(no),
            licenceNo = no,
            licenceType = o.optString("licence_type"),
            status = o.optString("status"),
            commodities = if (crops == null) emptyList() else (0 until crops.length()).map { crops.getString(it) },
            issuedOn = o.str("issued_on"),
            expiresOn = o.str("expires_on"),
            businessName = o.optString("business_name"),
            province = o.str("province"),
            district = o.str("district"),
        )
    }
}
