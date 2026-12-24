package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorklogAddressTest {
    private fun t(a: String) = WorklogClient.parse(a)

    @Test fun localNamesDefaultToHttpOnWorklogPort() {
        val nas = t("nas")!!; assertFalse(nas.https); assertEquals(3000, nas.port)
        val lan = t("nas:3000")!!; assertFalse(lan.https); assertEquals(3000, lan.port)
        val ip = t("192.168.1.20")!!; assertFalse(ip.https)
        val ts = t("100.101.102.103:3000")!!; assertFalse(ts.https)
    }

    @Test fun publicNamesDefaultToHttpsOn443() {
        val cf = t("worklog.tomlowndes.co.uk")!!
        assertTrue(cf.https); assertEquals(443, cf.port)
    }

    @Test fun explicitHttpToAPublicNameIsRefused() {
        assertNull(t("http://worklog.tomlowndes.co.uk"))
    }

    @Test fun explicitHttpsIsKept() {
        val s = t("https://nas:3443")!!
        assertTrue(s.https); assertEquals(3443, s.port)
    }

    @Test fun junkIsNull() {
        assertNull(t(""))
        assertNull(t("ftp://nas"))
    }
}
