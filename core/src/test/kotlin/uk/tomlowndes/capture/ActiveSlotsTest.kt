package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveSlotsTest {
    private fun p(title: String, status: String = "active", area: String? = null, modified: Long = 0) =
        IdeaSummary(title, "", 0, 0, null, status, modified, area = area)

    private fun five() = (1..5).map { p("P$it", modified = it.toLong()) }

    @Test fun exactlyFiveIsFullSoAnotherNeedsRoom() {
        assertTrue(ActiveSlots.needsRoom(five()))
        assertEquals(0, ActiveSlots.free(five()))
    }

    @Test fun fourLeavesOneFreeAndNoSwap() {
        assertFalse(ActiveSlots.needsRoom(five().drop(1)))
        assertEquals(1, ActiveSlots.free(five().drop(1)))
    }

    @Test fun moreThanFiveStillNeedsRoomAndListsThemAll() {
        val six = five() + p("P6", modified = 6)
        assertTrue(ActiveSlots.needsRoom(six))
        assertEquals(6, ActiveSlots.oldestFirst(six).size)
        assertEquals(0, ActiveSlots.free(six))
    }

    @Test fun ideasPausedDoneAndWorkDoNotCount() {
        val mixed = five().drop(1) + listOf(
            p("Idea", status = "idea"), p("Paused", status = "paused"), p("Done", status = "done"),
            p("Job", area = "work")
        )
        assertFalse(ActiveSlots.needsRoom(mixed))
        assertEquals(1, ActiveSlots.free(mixed))
    }

    @Test fun busySpellLowersTheLimitToThree() {
        val three = (1..3).map { p("Q$it") }
        assertTrue(ActiveSlots.needsRoom(three, busySpell = true))
        assertFalse(ActiveSlots.needsRoom(three, busySpell = false))
    }

    @Test fun sheetListsTheLongestUntouchedFirst() {
        val all = listOf(p("New", modified = 30), p("Old", modified = 1), p("Mid", modified = 10))
        assertEquals(listOf("Old", "Mid", "New"), ActiveSlots.oldestFirst(all).map { it.title })
    }

    @Test fun planPicksOneAndBringsInTheNewOne() {
        val all = five()
        val incoming = p("Incoming", status = "idea")
        val plan = ActiveSlots.plan(all, "P1", ActiveSlots.Action.PAUSE, incoming)!!
        assertEquals(ActiveSlots.Change("P1", "active", "paused"), plan[0])
        assertEquals(ActiveSlots.Change("Incoming", "idea", "active"), plan[1])
        assertNull(ActiveSlots.plan(all, "Not there", ActiveSlots.Action.FINISH, incoming))
    }

    @Test fun saveThatFailsHalfwayPutsTheFirstBack() {
        val written = mutableMapOf("P1" to "active", "Incoming" to "idea")
        val changes = listOf(ActiveSlots.Change("P1", "active", "paused"), ActiveSlots.Change("Incoming", "idea", "active"))
        val ok = ActiveSlots.apply(changes) { title, status ->
            if (title == "Incoming" && status == "active") throw RuntimeException("disk full")
            written[title] = status
        }
        assertFalse(ok)
        assertEquals("active", written["P1"])
        assertEquals("idea", written["Incoming"])
    }

    @Test fun saveThatWorksWritesBoth() {
        val written = mutableMapOf("P1" to "active", "Incoming" to "idea")
        val changes = listOf(ActiveSlots.Change("P1", "active", "paused"), ActiveSlots.Change("Incoming", "idea", "active"))
        assertTrue(ActiveSlots.apply(changes) { t, s -> written[t] = s })
        assertEquals("paused", written["P1"])
        assertEquals("active", written["Incoming"])
    }

    @Test fun pickYourFiveWithoutAnIncomingProjectOnlyMovesThePicked() {
        val plan = ActiveSlots.plan(five(), "P2", ActiveSlots.Action.BIN, null)!!
        assertEquals(listOf(ActiveSlots.Change("P2", "active", "done")), plan)
    }

    @Test fun pickFiveKeepsTheTickedAndPausesTheRest() {
        val seven = (1..7).map { p("P$it", modified = it.toLong()) }
        val plan = ActiveSlots.pauseRest(seven, setOf("P1", "P2", "P3", "P4", "P5"))!!
        assertEquals(listOf("P6", "P7"), plan.map { it.title })
        assertTrue(plan.all { it.to == "paused" })
    }

    @Test fun pickFiveRefusesMoreThanFiveOrAnUnknownOne() {
        val seven = (1..7).map { p("P$it") }
        assertNull(ActiveSlots.pauseRest(seven, setOf("P1", "P2", "P3", "P4", "P5", "P6")))
        assertNull(ActiveSlots.pauseRest(seven, setOf("Nope")))
    }

    @Test fun undoPutsEverythingBack() {
        val seven = (1..7).map { p("P$it") }
        val plan = ActiveSlots.pauseRest(seven, setOf("P1", "P2", "P3", "P4", "P5"))!!
        val written = seven.associate { it.title to it.status }.toMutableMap()
        ActiveSlots.apply(plan) { t, st -> written[t] = st }
        assertEquals("paused", written["P6"])
        ActiveSlots.apply(ActiveSlots.undo(plan)) { t, st -> written[t] = st }
        assertEquals("active", written["P6"])
        assertEquals("active", written["P7"])
    }
}
