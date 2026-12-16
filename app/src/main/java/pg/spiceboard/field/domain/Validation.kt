package pg.spiceboard.field.domain

/** Validation failures. The UI maps each one to a translated string. */
enum class ValidationError {
    REQUIRED, NOT_A_NUMBER, OUT_OF_RANGE, NOT_WHOLE_NUMBER, INVALID_PHONE, YEAR_OUT_OF_RANGE,
    CONSENT_REQUIRED, GPS_REQUIRED, SELECT_ONE, PIN_TOO_SHORT, PIN_MISMATCH, PIN_WRONG,
    TOO_FEW_POINTS, FEMALE_MORE_THAN_TOTAL, OVERRIDE_REASON_REQUIRED, DATE_IN_FUTURE,
}

/**
 * Hard limits. Values outside these are almost certainly typing mistakes (e.g. 3500 instead
 * of 35.00). They are deliberately generous; tighten once real pilot data is available.
 */
object Limits {
    const val MOISTURE_PCT_MIN = 5.0
    const val MOISTURE_PCT_MAX = 60.0
    const val PRICE_KINA_PER_KG_MIN = 0.50
    const val PRICE_KINA_PER_KG_MAX = 2000.0
    const val QUANTITY_KG_MIN = 0.01
    const val QUANTITY_KG_MAX = 20_000.0
    const val BEAN_LENGTH_CM_MIN = 5.0
    const val BEAN_LENGTH_CM_MAX = 35.0
    const val SPLIT_PCT_MAX = 100.0
    const val FOREIGN_MATTER_PCT_MAX = 100.0
    const val DEFECTS_PCT_MAX = 100.0
    const val PLOT_AREA_HA_MIN = 0.001
    const val PLOT_AREA_HA_MAX = 200.0
    const val VINE_COUNT_MAX = 200_000
    const val ATTENDEES_MAX = 2_000
    const val BIRTH_YEAR_MIN = 1920
    const val PLANTING_YEAR_MIN = 1950
    const val MIN_FARMER_AGE = 15
    const val PIN_MIN_LENGTH = 4
    const val PIN_MAX_LENGTH = 8
    const val BOUNDARY_MIN_POINTS = 3
}

object Validators {

    /** Accepts "12.5" and "12,5" (phones set to some locales type a comma). */
    fun parseDecimal(raw: String): Double? =
        raw.trim().replace(',', '.').takeIf { it.isNotEmpty() }?.toDoubleOrNull()?.takeIf { it.isFinite() }

    fun parseInt(raw: String): Int? = raw.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()

    fun required(raw: String): ValidationError? = if (raw.isBlank()) ValidationError.REQUIRED else null

    fun <T> requiredChoice(value: T?): ValidationError? = if (value == null) ValidationError.SELECT_ONE else null

    fun decimal(raw: String, min: Double, max: Double, required: Boolean = true): ValidationError? {
        if (raw.isBlank()) return if (required) ValidationError.REQUIRED else null
        val v = parseDecimal(raw) ?: return ValidationError.NOT_A_NUMBER
        return if (v < min || v > max) ValidationError.OUT_OF_RANGE else null
    }

    fun integer(raw: String, min: Int, max: Int, required: Boolean = true): ValidationError? {
        if (raw.isBlank()) return if (required) ValidationError.REQUIRED else null
        if (parseDecimal(raw) == null) return ValidationError.NOT_A_NUMBER
        val v = parseInt(raw) ?: return ValidationError.NOT_WHOLE_NUMBER
        return if (v < min || v > max) ValidationError.OUT_OF_RANGE else null
    }

    fun year(raw: String, min: Int, currentYear: Int, required: Boolean = false): ValidationError? {
        if (raw.isBlank()) return if (required) ValidationError.REQUIRED else null
        val v = parseInt(raw) ?: return ValidationError.NOT_A_NUMBER
        return if (v < min || v > currentYear) ValidationError.YEAR_OUT_OF_RANGE else null
    }

    /** PNG numbers: 8-digit mobiles (7xxxxxxx) or 7-digit landlines, optional +675 / 675 prefix. */
    fun phone(raw: String): ValidationError? {
        if (raw.isBlank()) return null
        val digits = normalisePhone(raw) ?: return ValidationError.INVALID_PHONE
        return if (digits.length == 7 || (digits.length == 8 && digits.startsWith("7"))) null
        else ValidationError.INVALID_PHONE
    }

    /** Strips spaces, dashes and the +675 country code. Returns null if non-digits remain. */
    fun normalisePhone(raw: String): String? {
        var s = raw.trim().replace(" ", "").replace("-", "")
        if (s.startsWith("+675")) s = s.removePrefix("+675")
        else if (s.startsWith("00675")) s = s.removePrefix("00675")
        else if (s.length > 8 && s.startsWith("675")) s = s.removePrefix("675")
        return s.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
    }

    fun pin(pin: String): ValidationError? =
        if (pin.length < Limits.PIN_MIN_LENGTH || pin.length > Limits.PIN_MAX_LENGTH || !pin.all(Char::isDigit))
            ValidationError.PIN_TOO_SHORT else null

    fun notInFuture(epochMillis: Long, nowMillis: Long): ValidationError? =
        // One day of slack: phone clocks in the field are often slightly wrong.
        if (epochMillis > nowMillis + 24L * 60 * 60 * 1000) ValidationError.DATE_IN_FUTURE else null
}

/** Small helper so form validation reads as a list of rules. */
class ErrorCollector {
    val errors = linkedMapOf<String, ValidationError>()
    fun check(field: String, error: ValidationError?) {
        if (error != null && field !in errors) errors[field] = error
    }
}

fun validate(block: ErrorCollector.() -> Unit): Map<String, ValidationError> =
    ErrorCollector().apply(block).errors
