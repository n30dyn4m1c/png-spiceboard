package pg.spiceboard.field.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ValidatorsTest {
    @Test fun decimalAcceptsCommaAndDot() {
        assertEquals(12.5, Validators.parseDecimal("12,5")!!, 1e-9)
        assertEquals(12.5, Validators.parseDecimal(" 12.5 ")!!, 1e-9)
        assertNull(Validators.parseDecimal("abc"))
        assertNull(Validators.parseDecimal(""))
    }

    @Test fun moistureRange() {
        val v = { s: String -> Validators.decimal(s, Limits.MOISTURE_PCT_MIN, Limits.MOISTURE_PCT_MAX) }
        assertNull(v("32"))
        assertEquals(ValidationError.OUT_OF_RANGE, v("320"))
        assertEquals(ValidationError.OUT_OF_RANGE, v("2"))
        assertEquals(ValidationError.REQUIRED, v(""))
        assertEquals(ValidationError.NOT_A_NUMBER, v("3o"))
    }

    @Test fun optionalDecimalMayBeBlank() {
        assertNull(Validators.decimal("", 0.0, 10.0, required = false))
    }

    @Test fun integerRejectsFractions() {
        assertEquals(ValidationError.NOT_WHOLE_NUMBER, Validators.integer("12.5", 0, 100))
        assertNull(Validators.integer("12", 0, 100))
    }

    @Test fun pngPhones() {
        assertNull(Validators.phone("7123 4567"))
        assertNull(Validators.phone("+675 7123 4567"))
        assertNull(Validators.phone("4562345"))          // 7-digit landline
        assertNull(Validators.phone(""))                 // optional
        assertEquals(ValidationError.INVALID_PHONE, Validators.phone("12345678"))
        assertEquals(ValidationError.INVALID_PHONE, Validators.phone("71x34567"))
    }

    @Test fun years() {
        assertNull(Validators.year("1980", Limits.BIRTH_YEAR_MIN, 2026))
        assertEquals(ValidationError.YEAR_OUT_OF_RANGE, Validators.year("2030", Limits.BIRTH_YEAR_MIN, 2026))
        assertNull(Validators.year("", Limits.BIRTH_YEAR_MIN, 2026))
    }

    @Test fun pins() {
        assertNull(Validators.pin("1234"))
        assertEquals(ValidationError.PIN_TOO_SHORT, Validators.pin("123"))
        assertEquals(ValidationError.PIN_TOO_SHORT, Validators.pin("12a4"))
    }

    @Test fun collectorKeepsFirstErrorPerField() {
        val errors = validate {
            check("a", ValidationError.REQUIRED)
            check("a", ValidationError.OUT_OF_RANGE)
            check("b", null)
        }
        assertEquals(mapOf("a" to ValidationError.REQUIRED), errors)
    }

    @Test fun ageBands() {
        assertEquals(AgeBand.AGE_35_44, AgeBands.forBirthYear(1985, 2026))
        assertEquals(AgeBand.AGE_65_PLUS, AgeBands.forBirthYear(1950, 2026))
        assertNull(AgeBands.forBirthYear(2020, 2026))
    }
}
