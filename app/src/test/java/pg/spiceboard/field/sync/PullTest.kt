package pg.spiceboard.field.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pg.spiceboard.field.data.model.RecordMeta
import pg.spiceboard.field.domain.Commodity
import pg.spiceboard.field.domain.SyncStatus

class PullTest {
    private fun meta(status: SyncStatus, version: Int) =
        RecordMeta("u", "d", 1L, 2L, "u", syncStatus = status, version = version)

    @Test fun localEditsAreNeverOverwritten() {
        assertTrue(PullMerge.shouldReplace(null, meta(SyncStatus.SYNCED, 1)))
        assertTrue(PullMerge.shouldReplace(meta(SyncStatus.SYNCED, 2), meta(SyncStatus.SYNCED, 3)))
        assertTrue(PullMerge.shouldReplace(meta(SyncStatus.SYNCED, 3), meta(SyncStatus.SYNCED, 3)))
        assertFalse(PullMerge.shouldReplace(meta(SyncStatus.SYNCED, 4), meta(SyncStatus.SYNCED, 3)))
        assertFalse(PullMerge.shouldReplace(meta(SyncStatus.PENDING, 1), meta(SyncStatus.SYNCED, 9)))
        assertFalse(PullMerge.shouldReplace(meta(SyncStatus.CONFLICT, 1), meta(SyncStatus.SYNCED, 9)))
    }

    private val page = """
        {"areas": [{"province": "East Sepik", "district": null}], "more": true, "cursor": "c2",
         "farmers": [{"id": "f1", "created_by": "o", "device_id": "d9", "created_at": 1733000000000,
           "updated_at": 1733000000001, "updated_by": "o", "version": 2, "deleted": false, "full_name": "Mary Kaupa",
           "gender": "FEMALE", "birth_year": 1985, "age_band": "AGE_35_44", "phone": null, "province": "East Sepik",
           "district": "Wewak", "llg": "Wewak Islands", "village": "Kairiru", "group_name": null, "photo": null,
           "consent_given": true, "consent_at": 1733000000000, "notes": null},
           {"id": "broken"}],
         "plots": [{"id": "p1", "created_by": "o", "device_id": "d9", "created_at": 1733000000000,
           "updated_at": 1733000000001, "updated_by": "o", "version": 1, "deleted": false, "farmer_id": "f1",
           "name": "Garden", "commodity": "SAFFRON", "variety": null, "area_ha": 0.5, "area_source": "GPS_BOUNDARY",
           "vine_count": 400, "planting_year": 2020, "latitude": -3.55, "longitude": 143.63, "gps_accuracy_m": 6.0,
           "boundary": [{"lat": -3.55, "lng": 143.63}, {"lat": -3.551, "lng": 143.631}], "notes": null}],
         "register": {"etag": "r1", "licences": [{"licence_no": "SB-123", "licence_type": "BUYER", "status": "ACTIVE",
           "commodities": ["VANILLA"], "issued_on": "2026-01-01", "expires_on": "2026-12-31",
           "business_name": "Sepik Spice", "province": "East Sepik", "district": null}]},
         "reference": null}
    """.trimIndent()

    @Test fun decodesAPullPageAsSyncedRecords() {
        val p = SyncJson.decodePullResponse(page, now = 42L)
        assertEquals("c2", p.cursor)
        assertTrue(p.more)
        assertEquals(1, p.farmers.size) // the broken one is skipped
        val f = p.farmers[0]
        assertEquals(SyncStatus.SYNCED, f.meta.syncStatus)
        assertEquals(2, f.meta.version)
        assertEquals(42L, f.meta.syncedAt)
        assertEquals(1985, f.birthYear)
        assertNull(f.phone)
        val plot = p.plots[0]
        assertEquals(Commodity.OTHER, plot.commodity) // unknown code stays readable
        assertEquals(2, plot.boundary.size)
        assertEquals("SB123", p.register!!.licences[0].licenceKey)
        assertEquals(listOf("VANILLA"), p.register!!.licences[0].commodities)
        assertNull(p.reference)
    }
}
