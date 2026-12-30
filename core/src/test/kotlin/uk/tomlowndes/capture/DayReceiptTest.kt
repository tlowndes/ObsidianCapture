package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalDateTime

class DayReceiptTest {
    @get:Rule val tmp = TemporaryFolder()
    private val day = LocalDate.of(2026, 12, 29)

    private val habits = Habits.parse(
        "# Habits\n\n## Log\n| Date | Water ml | Done |\n|---|---|---|\n| 2026-12-29 | 1500 | Coffee=3, Monster=1, mood=4 |\n"
    )

    private fun data() = DayReceipt.gather(
        day,
        done = listOf("Book car service #task", "Send invoice", "Reply to Priya", "Water the plants").map { DoneTask(it, day, "a.md") } +
            DoneTask("Yesterday's", day.minusDays(1), "a.md"),
        quests = listOf(QuestDay(day, "Go left", QuestState.DONE, day.atTime(18, 0))),
        focus = listOf(FocusSession(day.atTime(9, 0), "x", 25), FocusSession(day.plusDays(1).atTime(1, 0), "late", 25),
            FocusSession(day.atTime(2, 0), "last night", 25)),
        habits = habits, moved = 2,
    )

    @Test fun `the day is gathered from what is already kept`() {
        val d = data()
        assertEquals(listOf("Book car service", "Send invoice", "Reply to Priya", "Water the plants"), d.tasks)
        assertEquals(1, d.quests)
        assertEquals(50, d.focusMin)
        assertEquals(listOf(Poured("Water", 6, "1.5 L"), Poured("Coffee", 3), Poured("Monster", 1)), d.drinks)
        assertEquals(4, d.mood)
    }

    @Test fun `it reads like the sample, with mood off`() {
        val lines = DayReceipt.build(data(), ReceiptOptions(), 42, "DECENT")
        val text = lines.joinToString("\n")
        assertTrue(text.contains("TUE 29 DEC 2026"))
        assertTrue(text.contains("Receipt no. 0042"))
        assertTrue(text.contains("4  TASKS DONE\n     Book car service\n     Send invoice\n     Reply to Priya\n     + 1 more"))
        assertTrue(text.contains("50m FOCUS"))
        assertTrue(text.contains("VOID\n2  TASKS MOVED TO TOMORROW"))
        assertFalse(text.contains("MOOD"))
        assertTrue(lines.all { it.length <= DayReceipt.WIDTH })
        assertTrue(DayReceipt.build(data(), ReceiptOptions(mood = true), 1, "OK").any { it.startsWith("MOOD") && it.endsWith("GOOD") })
    }

    @Test fun `an empty day is short and has no zeros`() {
        val lines = DayReceipt.build(DayData(day), ReceiptOptions(), 1, "RESTED")
        val text = lines.joinToString("\n")
        assertTrue(text.contains("Nothing rung up today"))
        assertTrue(text.contains("RESTED"))
        assertFalse(text.contains("TASK") || text.contains("DRINKS") || text.contains("VOID") || text.contains("FOCUS"))
    }

    @Test fun `making a day again replaces its copy and keeps notes around it`() {
        val v = FileVault(tmp.newFolder())
        ReceiptBook.make(v, DayData(day.minusDays(1)), ReceiptOptions())
        val first = ReceiptBook.make(v, DayData(day), ReceiptOptions())
        val path = ReceiptBook.path(day)
        VaultIo.write(v, path, VaultIo.read(v, path) + "My own note.\n")
        val again = ReceiptBook.make(v, data(), ReceiptOptions())
        val text = VaultIo.read(v, path)
        assertEquals(first.number, again.number)
        assertEquals(2, again.number)
        assertEquals(2, ReceiptBook.parse(text).size)
        assertEquals(again.lines, ReceiptBook.parse(text).last().lines)
        assertTrue(text.contains("## 2026-12-29 Tue\n```"))
        assertTrue(text.contains("My own note."))
        assertFalse(text.contains("- [ ]"))
        assertEquals(listOf(day, day.minusDays(1)), ReceiptBook.all(v).map { it.date })
    }

    @Test fun `the total word is not the same two days running`() {
        val v = FileVault(tmp.newFolder())
        val totals = (0L..6L).map { ReceiptBook.make(v, DayData(day.plusDays(it)), ReceiptOptions()).total }
        totals.zipWithNext().forEach { (a, b) -> assertNotEquals(a, b) }
    }

    @Test fun `before four it is still yesterday`() {
        assertEquals(day, DayReceipt.dayOf(LocalDateTime.of(2026, 12, 30, 3, 59)))
        assertEquals(day.plusDays(1), DayReceipt.dayOf(LocalDateTime.of(2026, 12, 30, 4, 0)))
    }
}
