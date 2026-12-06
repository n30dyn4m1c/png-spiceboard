package pg.spiceboard.field.sync

import org.json.JSONArray
import org.json.JSONObject
import pg.spiceboard.field.data.model.Farmer
import pg.spiceboard.field.data.model.Harvest
import pg.spiceboard.field.data.model.InspectionLot
import pg.spiceboard.field.data.model.Plot
import pg.spiceboard.field.data.model.Purchase
import pg.spiceboard.field.data.model.RecordMeta
import pg.spiceboard.field.data.model.User
import pg.spiceboard.field.data.model.Visit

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
        put("mould_present", i.mouldPresent)
        putOrNull("suggested_grade", i.suggestedGrade?.name)
        put("grade", i.grade.name)
        put("photos", JSONArray(i.photos))
        location(i.latitude, i.longitude, i.gpsAccuracyM)
        putOrNull("notes", i.notes)
    }
}
