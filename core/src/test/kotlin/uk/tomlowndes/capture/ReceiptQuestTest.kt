package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalDateTime

class ReceiptQuestTest {
    @get:Rule val tmp = TemporaryFolder()
    private val day = LocalDate.of(2026, 12, 30)

    @Test fun `quests come from bullets under their headings, not from tasks`() {
        val q = ReceiptQuest.quests("# Receipt quests\n\nOne per line.\n\n- Loose one\n## Look\n- Find a sign\n- [ ] a task\n- find a SIGN\n")
        assertEquals(listOf(Quest("Loose one", "Mine"), Quest("Find a sign", "Look")), q)
        assertTrue(ReceiptQuest.quests(ReceiptQuest.STARTER).size > 30)
    }

    @Test fun `log lines round trip`() {
        val days = listOf(
            QuestDay(day.minusDays(2), "Eat a pear · slowly", QuestState.DONE, day.minusDays(2).atTime(14, 20)),
            QuestDay(day.minusDays(1), "Look up", QuestState.DONE, day.atTime(9, 5)),
            QuestDay(day, "Go out", QuestState.PRINTED),
        )
        assertEquals("- 2026-12-29 · Look up · done 2026-12-30 09:05", ReceiptQuest.line(days[1]))
        assertEquals(days, ReceiptQuest.log(ReceiptQuest.LOG_HEADER + days.joinToString("\n") { ReceiptQuest.line(it) } + "\n- junk\n"))
        assertEquals(2, ReceiptQuest.doneCount(days))
        assertEquals(3, ReceiptQuest.number(days, day))
    }

    @Test fun `the pick holds all day and rests recent quests`() {
        val qs = (1..5).map { Quest("Quest $it", "Look") }
        assertEquals(ReceiptQuest.pick(qs, emptyList(), day), ReceiptQuest.pick(qs, emptyList(), day))
        val log = (1..4).map { QuestDay(day.minusDays(5L - it), "Quest $it", QuestState.DONE, day.atTime(9, 0)) }
        assertEquals("Quest 5", ReceiptQuest.pick(qs, log, day)!!.text)
        assertNull(ReceiptQuest.pick(emptyList(), emptyList(), day))
        assertEquals("Quest 1", ReceiptQuest.pick(qs.take(1), log, day, not = "Quest 1")!!.text)
    }

    @Test fun `the QR link names the day`() {
        assertEquals("flightdeck://quest/2026-12-30", ReceiptQuest.link(day))
        assertEquals(day, ReceiptQuest.parseLink(" flightdeck://quest/2026-12-30/ "))
        assertNull(ReceiptQuest.parseLink("flightdeck://quest/hom042"))
        assertNull(ReceiptQuest.parseLink("flightdeck://clear/hom042"))
        assertNull(TicketRail.parseLink(ReceiptQuest.link(day)))
    }

    @Test fun `swap, print, scan and undo in a vault`() {
        val v = FileVault(tmp.root)
        val first = ReceiptQuest.forDay(v, day)!!
        assertNull(v.read(ReceiptQuest.LOG))
        val second = ReceiptQuest.swap(v, day)!!
        assertNotEquals(first.text, second.text)
        assertEquals(second, ReceiptQuest.forDay(v, day))
        ReceiptQuest.printed(v, second)
        // On paper now, so it can't be swapped from under the slip.
        assertEquals(second.text, ReceiptQuest.swap(v, day)!!.text)
        val at = LocalDateTime.of(2026, 12, 31, 8, 15)
        val (before, after) = ReceiptQuest.done(v, day, at)!!
        assertEquals(QuestState.PRINTED, before.state)
        assertEquals(at, after.doneAt)
        ReceiptQuest.printed(v, second)
        assertEquals(QuestState.DONE, ReceiptQuest.forDay(v, day)!!.state)
        ReceiptQuest.save(v, before)
        assertEquals(before, ReceiptQuest.forDay(v, day))
        assertNull(ReceiptQuest.done(v, day.minusDays(9), at))
        assertEquals(1, ReceiptQuest.loadLog(v).size)
        // The log must never add tasks to the vault.
        assertFalse(v.read(ReceiptQuest.LOG)!!.contains("- ["))
    }

    @Test fun `your own quests go under Mine once`() {
        val v = FileVault(tmp.root)
        assertTrue(ReceiptQuest.add(v, "  Ring   Gran "))
        assertFalse(ReceiptQuest.add(v, "ring gran"))
        assertTrue(ReceiptQuest.add(v, "Bake bread"))
        assertFalse(ReceiptQuest.add(v, " "))
        assertEquals(listOf("Ring Gran", "Bake bread"), ReceiptQuest.loadQuests(v).filter { it.kind == "Mine" }.map { it.text })
    }
}
