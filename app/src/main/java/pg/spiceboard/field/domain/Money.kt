package pg.spiceboard.field.domain

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Money is stored as whole toea (1 Kina = 100 toea) in Long columns. Floating point
 * would make totals drift by a toea here and there, which buyers and auditors notice.
 */
object Money {
    fun kinaToToea(raw: String): Long? {
        val cleaned = raw.trim().removePrefix("K").removePrefix("k").replace(',', '.').trim()
        if (cleaned.isEmpty()) return null
        return try {
            BigDecimal(cleaned).setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact()
        } catch (e: NumberFormatException) {
            null
        } catch (e: ArithmeticException) {
            null
        }
    }

    /** total = kg x price, rounded half-up to the nearest toea. */
    fun totalToea(quantityKg: Double, pricePerKgToea: Long): Long =
        BigDecimal.valueOf(quantityKg).multiply(BigDecimal.valueOf(pricePerKgToea))
            .setScale(0, RoundingMode.HALF_UP).toLong()

    fun format(toea: Long): String {
        val sign = if (toea < 0) "-" else ""
        val abs = kotlin.math.abs(toea)
        val kina = abs / 100
        val rest = abs % 100
        val grouped = kina.toString().reversed().chunked(3).joinToString(",").reversed()
        return "${sign}K$grouped.${rest.toString().padStart(2, '0')}"
    }
}
