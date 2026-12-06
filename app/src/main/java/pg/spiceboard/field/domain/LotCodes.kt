package pg.spiceboard.field.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Human-readable, QR-ready lot code, e.g. "VAN-261206-7F3A2C".
 * The record's UUID stays the real key; this code is for labels, receipts and phone calls.
 * Six hex characters from a random UUID give ~16.7M values per commodity per day, so
 * collisions between offline phones are very unlikely; the server should still enforce
 * uniqueness and re-issue on the rare clash.
 */
object LotCodes {
    private val DATE = DateTimeFormatter.ofPattern("yyMMdd")

    fun generate(commodity: Commodity, epochMillis: Long, uuid: String, zone: ZoneId = PNG_ZONE): String {
        val date = DATE.format(Instant.ofEpochMilli(epochMillis).atZone(zone))
        val suffix = uuid.replace("-", "").take(6).uppercase()
        return "${commodity.name.take(3)}-$date-$suffix"
    }

    val PNG_ZONE: ZoneId = ZoneId.of("Pacific/Port_Moresby")
}
