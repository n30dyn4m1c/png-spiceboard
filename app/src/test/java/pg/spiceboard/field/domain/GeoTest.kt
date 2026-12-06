package pg.spiceboard.field.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoTest {
    @Test fun squareOfAbout100mIsAboutOneHectare() {
        // ~100 m x 100 m square near Wewak (lat -3.55).
        val dLat = 100.0 / 111_195.0
        val dLng = 100.0 / (111_195.0 * kotlin.math.cos(Math.toRadians(-3.55)))
        val p = listOf(
            GeoPoint(-3.55, 143.63), GeoPoint(-3.55, 143.63 + dLng),
            GeoPoint(-3.55 + dLat, 143.63 + dLng), GeoPoint(-3.55 + dLat, 143.63),
        )
        assertEquals(1.0, Geo.polygonAreaHa(p), 0.01)
        assertEquals(1.0, Geo.polygonAreaHa(p.reversed()), 0.01) // orientation independent
    }

    @Test fun fewerThanThreePointsHasNoArea() {
        assertEquals(0.0, Geo.polygonAreaHa(listOf(GeoPoint(0.0, 0.0), GeoPoint(1.0, 1.0))), 0.0)
    }

    @Test fun encodeDecodeRoundTrip() {
        val pts = listOf(GeoPoint(-3.5512345, 143.6312345), GeoPoint(-2.6, 141.3))
        assertEquals(pts, GeoPoint.decode(GeoPoint.encode(pts)))
        assertEquals(emptyList<GeoPoint>(), GeoPoint.decode(""))
        assertEquals(emptyList<GeoPoint>(), GeoPoint.decode(null))
    }

    @Test fun pngBox() {
        assertTrue(Geo.isInsidePng(-3.55, 143.63))   // Wewak
        assertTrue(Geo.isInsidePng(-2.68, 141.30))   // Vanimo
        assertFalse(Geo.isInsidePng(0.0, 0.0))
        assertFalse(Geo.isValid(0.0, 0.0))
    }

    @Test fun quality() {
        assertEquals(GpsQuality.GOOD, Geo.quality(8f))
        assertEquals(GpsQuality.FAIR, Geo.quality(25f))
        assertEquals(GpsQuality.POOR, Geo.quality(80f))
    }
}
