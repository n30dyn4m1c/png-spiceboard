package pg.spiceboard.field.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerUrlsTest {
    @Test fun addsHttpsAndTrims() {
        assertEquals("https://spice.example.pg", ServerUrls.normalise("  spice.example.pg/ ", allowHttp = false))
        assertEquals("https://spice.example.pg/board", ServerUrls.normalise("https://spice.example.pg/board/", false))
        assertEquals("https://10.0.0.5:8443", ServerUrls.normalise("10.0.0.5:8443", false))
    }

    @Test fun refusesPlainHttpInRelease() {
        assertNull(ServerUrls.normalise("http://spice.example.pg", allowHttp = false))
        assertEquals("http://192.168.1.20:8080", ServerUrls.normalise("http://192.168.1.20:8080", allowHttp = true))
    }

    @Test fun refusesNonsense() {
        assertNull(ServerUrls.normalise("", false))
        assertNull(ServerUrls.normalise("spice board", false))
        assertNull(ServerUrls.normalise("ftp://spice.example.pg", true))
        assertNull(ServerUrls.normalise("https://", false))
        assertNull(ServerUrls.normalise("intranet", false))
    }
}
