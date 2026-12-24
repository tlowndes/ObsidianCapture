package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorklogLinkTest {
    @Test fun readsTheIdFromALine() {
        assertEquals(123L, WorklogLink.idOf("- [ ] Quote for garden job ⏱wl:123"))
        assertNull(WorklogLink.idOf("- [ ] Quote for garden job"))
    }

    @Test fun stripRemovesTheMarkerOnly() {
        assertEquals("Quote for garden job", WorklogLink.strip("Quote for garden job ⏱wl:123"))
        assertEquals("Pay council tax #money", WorklogLink.strip("Pay council tax #money"))
    }

    @Test fun withSetsReplacesAndRemoves() {
        assertEquals("Quote ⏱wl:9", WorklogLink.with("Quote", 9L))
        assertEquals("Quote ⏱wl:9", WorklogLink.with("Quote ⏱wl:4", 9L))
        assertEquals("Quote", WorklogLink.with("Quote ⏱wl:4", null))
    }
}
