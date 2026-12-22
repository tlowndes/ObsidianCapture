package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TrailTest {
    @Test fun backReturnsToTheScreenYouCameFrom() {
        val t = Trail("Tasks").to("Errands").to("Run")
        assertEquals("Errands", t.back().here)
        assertEquals("Tasks", t.back().back().here)
        assertFalse(t.back().back().canGoBack)
        assertEquals("Tasks", t.back().back().back().here)
    }

    @Test fun screensThatLinkToEachOtherDontLoop() {
        val t = Trail("Deck").to("Errands").to("Run").to("Errands")
        assertEquals(Trail("Errands", listOf("Deck")), t)
        assertEquals(t, t.to("Errands"))
    }

    @Test fun swapForgetsTheScreenInBetween() {
        assertEquals(Trail("Scan", listOf("Deck")), Trail("Deck").to("Snap").swap("Scan"))
        assertEquals(Trail("Deck"), Trail("Deck").to("Snap").swap("Deck"))
    }

    @Test fun startsWithNothingBehindAndStaysShort() {
        assertNull(Trail("Deck").before)
        val long = (1..50).fold(Trail(0)) { t, i -> t.to(i) }
        assertEquals(Trail.MAX, long.behind.size)
        assertEquals(49, long.before)
    }
}
