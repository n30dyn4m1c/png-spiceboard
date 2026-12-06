package pg.spiceboard.field.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

data class GeoPoint(val lat: Double, val lng: Double) {
    companion object {
        /** Compact text encoding for a Room column: "lat,lng;lat,lng". */
        fun encode(points: List<GeoPoint>): String =
            points.joinToString(";") { "${it.lat},${it.lng}" }

        fun decode(raw: String?): List<GeoPoint> {
            if (raw.isNullOrBlank()) return emptyList()
            return raw.split(";").mapNotNull { pair ->
                val parts = pair.split(",")
                if (parts.size != 2) return@mapNotNull null
                val lat = parts[0].toDoubleOrNull()
                val lng = parts[1].toDoubleOrNull()
                if (lat == null || lng == null) null else GeoPoint(lat, lng)
            }
        }
    }
}

/** One location reading from the phone's GPS. */
data class GpsFix(
    val lat: Double,
    val lng: Double,
    val accuracyM: Float,
    val timeMillis: Long,
)

enum class GpsQuality { GOOD, FAIR, POOR }

object Geo {
    private const val EARTH_RADIUS_M = 6_371_008.8

    // Thresholds for the on-screen indicator. Under vanilla shade, 10-20 m is typical.
    const val GOOD_ACCURACY_M = 10f
    const val FAIR_ACCURACY_M = 30f

    fun quality(accuracyM: Float): GpsQuality = when {
        accuracyM <= GOOD_ACCURACY_M -> GpsQuality.GOOD
        accuracyM <= FAIR_ACCURACY_M -> GpsQuality.FAIR
        else -> GpsQuality.POOR
    }

    fun isValid(lat: Double, lng: Double): Boolean =
        lat in -90.0..90.0 && lng in -180.0..180.0 && !(lat == 0.0 && lng == 0.0)

    /** Rough PNG bounding box; used only to warn about an obviously wrong fix. */
    fun isInsidePng(lat: Double, lng: Double): Boolean = lat in -12.0..0.5 && lng in 140.0..160.5

    /**
     * Area of a walked boundary in hectares. Projects points onto a local flat plane
     * (equirectangular around the centroid) and applies the shoelace formula. Error is
     * negligible for smallholder plots (well under 1 km across) compared with GPS error.
     */
    fun polygonAreaHa(points: List<GeoPoint>): Double {
        if (points.size < 3) return 0.0
        val lat0 = points.map { it.lat }.average() * PI / 180.0
        val xs = points.map { it.lng * PI / 180.0 * EARTH_RADIUS_M * cos(lat0) }
        val ys = points.map { it.lat * PI / 180.0 * EARTH_RADIUS_M }
        var twiceArea = 0.0
        for (i in points.indices) {
            val j = (i + 1) % points.size
            twiceArea += xs[i] * ys[j] - xs[j] * ys[i]
        }
        return abs(twiceArea) / 2.0 / 10_000.0
    }
}
