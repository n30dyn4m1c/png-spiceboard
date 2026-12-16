package pg.spiceboard.field.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pg.spiceboard.field.data.model.ComplianceCase
import pg.spiceboard.field.data.model.Farmer
import pg.spiceboard.field.data.model.SiteAudit
import pg.spiceboard.field.data.model.Plot
import pg.spiceboard.field.data.model.Purchase
import pg.spiceboard.field.data.model.RecordMeta
import pg.spiceboard.field.data.model.User
import pg.spiceboard.field.domain.AuditOutcome
import pg.spiceboard.field.domain.AuditStage
import pg.spiceboard.field.domain.CaseType
import pg.spiceboard.field.domain.Commodity
import pg.spiceboard.field.domain.Gender
import pg.spiceboard.field.domain.GeoPoint
import pg.spiceboard.field.domain.ProductForm
import pg.spiceboard.field.domain.QualityGrade
import pg.spiceboard.field.domain.SellerType
import pg.spiceboard.field.domain.UserRole

class SyncJsonTest {
    private val meta = RecordMeta(
        createdBy = "u1", deviceId = "d1", createdAt = 1_733_000_000_000, updatedAt = 1_733_000_100_000,
        updatedBy = "u1", version = 3,
    )

    private val farmer = Farmer(
        id = "f1", fullName = "Mary Kaupa", gender = Gender.FEMALE, birthYear = null, ageBand = null,
        phone = null, province = "East Sepik", district = "Wewak", llg = "Wewak Islands", village = "Kairiru",
        groupName = null, photo = null, consentGiven = true, consentAt = 1_733_000_000_000, notes = null, meta = meta,
    )

    private fun batch(
        farmers: List<Farmer> = emptyList(),
        plots: List<Plot> = emptyList(),
        purchases: List<Purchase> = emptyList(),
        officers: List<User> = emptyList(),
    ) = SyncBatch(farmers, plots, emptyList(), emptyList(), purchases, emptyList(), officers = officers)

    @Test fun farmerUsesColumnNamesMillisAndExplicitNulls() {
        val json = SyncJson.encode(batch(farmers = listOf(farmer)))
        assertEquals(1, json.getInt("schema_version"))
        val f = json.getJSONArray("farmers").getJSONObject(0)
        assertEquals("f1", f.getString("id"))
        assertEquals("Mary Kaupa", f.getString("full_name"))
        assertEquals("FEMALE", f.getString("gender"))
        assertEquals(1_733_000_100_000, f.getLong("updated_at"))
        assertEquals(3, f.getInt("version"))
        assertFalse(f.getBoolean("deleted"))
        // Nulls are sent as JSON null, not dropped, so the server can clear a field.
        assertTrue(f.has("phone"))
        assertTrue(f.isNull("phone"))
        assertEquals(0, json.getJSONArray("visits").length())
    }

    @Test fun plotBoundaryIsListOfLatLng() {
        val plot = Plot(
            id = "p1", farmerId = "f1", name = "Garden", commodity = Commodity.VANILLA, variety = null,
            areaHa = 0.5, areaSource = null, vineCount = 300, plantingYear = 2020,
            latitude = -3.55, longitude = 143.63, gpsAccuracyM = 6.5f,
            boundary = listOf(GeoPoint(-3.55, 143.63), GeoPoint(-3.56, 143.64)), notes = null, meta = meta,
        )
        val p = SyncJson.encode(batch(plots = listOf(plot))).getJSONArray("plots").getJSONObject(0)
        val corner = p.getJSONArray("boundary").getJSONObject(1)
        assertEquals(-3.56, corner.getDouble("lat"), 1e-9)
        assertEquals(143.64, corner.getDouble("lng"), 1e-9)
        assertEquals(6.5, p.getDouble("gps_accuracy_m"), 1e-6)
        assertEquals("VANILLA", p.getString("commodity"))
    }

    @Test fun purchaseMoneyStaysInToea() {
        val purchase = Purchase(
            id = "x1", sellerType = SellerType.FARMER, farmerId = "f1", sellerName = "Mary", buyerName = "Buyer",
            buyerLicenceNo = null, purchaseDate = 1_733_000_000_000, commodity = Commodity.VANILLA,
            form = ProductForm.GREEN, grade = QualityGrade.A, quantityKg = 2.5, pricePerKgToea = 4_510,
            totalToea = 11_275, locationName = null, latitude = null, longitude = null, gpsAccuracyM = null,
            receiptPhoto = null, notes = null, meta = meta,
        )
        val p = SyncJson.encode(batch(purchases = listOf(purchase))).getJSONArray("purchases").getJSONObject(0)
        assertEquals(4_510, p.getLong("price_per_kg_toea"))
        assertEquals(11_275, p.getLong("total_toea"))
        assertEquals("A", p.getString("grade"))
    }

    @Test fun officersNeverIncludeThePinHash() {
        val user = User(id = "u1", displayName = "John", role = UserRole.SUPERVISOR, pinHash = "secret-hash", meta = meta)
        val json = SyncJson.encode(batch(officers = listOf(user)))
        val o = json.getJSONArray("officers").getJSONObject(0)
        assertEquals(setOf("id", "display_name", "role", "active"), o.keySet())
        assertFalse(json.toString().contains("secret-hash"))
    }

    @Test fun decodesAcceptedAndConflictsAndSkipsUnknownTables() {
        val body = JSONObject(
            """{"accepted":[{"table":"farmers","id":"f1","version":3},{"table":"cows","id":"c","version":1}],
               "conflicts":[{"table":"inspections","id":"i1","version":2,"kind":"STALE_VERSION","detail":"x"}]}""",
        ).toString()
        val r = SyncJson.decodePushResponse(body)
        assertEquals(listOf(AcceptedRecord(RecordTable.FARMER, "f1", 3)), r.records)
        assertEquals(listOf(AcceptedRecord(RecordTable.INSPECTION, "i1", 2)), r.conflicts)
    }

    @Test fun everyTableHasAWireKey() {
        assertEquals(RecordTable.entries.toSet(), SyncJson.tableKeys.keys)
    }

    @Test fun siteAuditAndItsCaseUseServerColumnNames() {
        val case = ComplianceCase(
            id = "c1", caseDate = 1_733_000_000_000, caseType = CaseType.AUDIT_NON_COMPLIANCE, businessName = "Wewak Spice",
            licenceNo = "SB-1", peopleInvolved = null, commodity = Commodity.CLOVES, quantityKg = null,
            description = "Mould in store", actionTaken = null, photos = emptyList(), locationName = null,
            latitude = null, longitude = null, gpsAccuracyM = null, meta = meta,
        )
        val audit = SiteAudit(
            id = "a1", auditDate = 1_733_000_000_000, businessName = "Wewak Spice", licenceNo = "SB-1",
            stage = AuditStage.STORAGE, commodity = Commodity.CLOVES, failedChecks = listOf("PEST_CONTROL"),
            outcome = AuditOutcome.NON_COMPLIANT, findings = "Mould in store", correctiveAction = null,
            followUpDate = null, lotCodes = listOf("CLV-1"), caseId = "c1", photos = emptyList(), locationName = null,
            latitude = -3.55, longitude = 143.63, gpsAccuracyM = 8f, meta = meta,
        )
        val json = SyncJson.encode(SyncBatch(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), listOf(case), listOf(audit)))
        val c = json.getJSONArray("compliance_cases").getJSONObject(0)
        assertEquals("AUDIT_NON_COMPLIANCE", c.getString("case_type"))
        assertEquals("CLOVES", c.getString("commodity"))
        val a = json.getJSONArray("site_audits").getJSONObject(0)
        assertEquals("STORAGE", a.getString("stage"))
        assertEquals("NON_COMPLIANT", a.getString("outcome"))
        assertEquals("PEST_CONTROL", a.getJSONArray("failed_checks").getString(0))
        assertEquals("c1", a.getString("case_id"))
        assertTrue(a.isNull("follow_up_date"))
        assertEquals(3, a.getInt("version"))
    }
}
