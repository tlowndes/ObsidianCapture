package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class RailSkipsTest {
    private val today = LocalDate.of(2026, 12, 4)
    private fun task(line: String, path: String = VaultTasks.QUICK_TASK) = TaskNote.parse(line)!!.copy(path = path)

    @Test fun `a skip lasts for its day only`() {
        val t = task("- [ ] #task Hoover the stairs 📅 2026-12-04")
        val saved = RailSkips.format(setOf(RailSkips.key(t)), today)
        assertTrue(RailSkips.isSkipped(t, RailSkips.parse(saved, today)))
        assertFalse(RailSkips.isSkipped(t, RailSkips.parse(saved, today.plusDays(1))))
    }

    @Test fun `skipped tasks leave the morning run`() {
        val a = task("- [ ] #task Hoover the stairs 📅 2026-12-04")
        val b = task("- [ ] #task Order printer paper 📅 2026-12-04")
        val keys = setOf(RailSkips.key(a))
        assertEquals(listOf(b), TicketRail.morningRun(RailSkips.without(listOf(a, b), keys), today))
        assertEquals(listOf(a), RailSkips.skipped(listOf(a, b), keys))
    }

    @Test fun `the same words in another note aren't skipped`() {
        val a = task("- [ ] #task Hoover the stairs")
        val b = task("- [ ] #task Hoover the stairs", "03 - Projects/House.md")
        assertFalse(RailSkips.isSkipped(b, setOf(RailSkips.key(a))))
    }

    @Test fun `nothing saved means nothing skipped`() {
        assertTrue(RailSkips.parse(null, today).isEmpty())
        assertTrue(RailSkips.parse("", today).isEmpty())
    }

    @Test fun `a marked ticket keeps its mark through the saved log`() {
        val t = task("- [ ] #task Order printer paper")
        val at = LocalDateTime.of(2026, 12, 4, 10, 15)
        val log = PrintLog.decode(PrintLog.encode(listOf(PrintLog.of(t, "ord043", at, marked = true))))
        assertTrue(PrintLog.isMarked(log, "ORD043"))
        assertEquals("MARKED 10:15", PrintLog.markedStamp(at, today))
        assertFalse(PrintLog.isMarked(PrintLog.decode(PrintLog.encode(listOf(PrintLog.of(t, "ord043", at)))), "ord043"))
    }
}
