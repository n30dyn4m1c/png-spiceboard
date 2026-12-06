package pg.spiceboard.field.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyTest {
    @Test fun parsesKina() {
        assertEquals(1250L, Money.kinaToToea("12.50"))
        assertEquals(1250L, Money.kinaToToea("K12,5"))
        assertEquals(1200L, Money.kinaToToea("12"))
        assertEquals(1201L, Money.kinaToToea("12.005"))
        assertNull(Money.kinaToToea("twelve"))
        assertNull(Money.kinaToToea(""))
    }

    @Test fun totalsRoundToToea() {
        // 2.345 kg x K45.10/kg = K105.7595 -> K105.76
        assertEquals(10576L, Money.totalToea(2.345, 4510L))
    }

    @Test fun formats() {
        assertEquals("K1,234,567.05", Money.format(123456705L))
        assertEquals("K0.50", Money.format(50L))
    }
}
