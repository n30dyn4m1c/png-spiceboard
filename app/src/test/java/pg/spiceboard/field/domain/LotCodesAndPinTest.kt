package pg.spiceboard.field.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

class LotCodesAndPinTest {
    @Test fun lotCodeUsesPngDate() {
        // 2026-12-05 15:00 UTC is already 6 December in PNG (UTC+10).
        val millis = ZonedDateTime.parse("2026-12-05T15:00:00Z").toInstant().toEpochMilli()
        val code = LotCodes.generate(Commodity.VANILLA, millis, "7f3a2c11-0000-4000-8000-000000000000")
        assertEquals("VAN-261206-7F3A2C", code)
    }

    @Test fun pinHashVerifies() {
        val stored = PinHasher.hash("4821", iterations = 1_000)
        assertTrue(PinHasher.verify("4821", stored))
        assertFalse(PinHasher.verify("4822", stored))
        assertFalse(PinHasher.verify("4821", "garbage"))
    }

    @Test fun samePinHashesDifferently() {
        assertFalse(PinHasher.hash("1234", 1_000) == PinHasher.hash("1234", 1_000))
    }
}
