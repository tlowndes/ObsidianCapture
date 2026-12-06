package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeAssistantTest {
    @Test fun `home assistant addresses`() {
        assertEquals(HomeAssistant.Ha(false, "homeassistant.local", 8123), HomeAssistant.ha("homeassistant.local"))
        assertEquals(HomeAssistant.Ha(false, "192.168.1.5", 8123), HomeAssistant.ha("http://192.168.1.5:8123/"))
        assertEquals(HomeAssistant.Ha(true, "x.ui.nabu.casa", 443), HomeAssistant.ha("https://x.ui.nabu.casa"))
        assertNull(HomeAssistant.ha(" "))
    }
}
