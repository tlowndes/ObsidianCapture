package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class PageScanTest {
    private val today = LocalDate.of(2026, 12, 7)

    @Test fun `reads Claude's reply into lines and the date box`() {
        val reply = """
            {"date_box": "07/12", "lines": [
              {"kind": "done", "text": "Bins out", "time": null, "unsure": []},
              {"kind": "task", "text": "Email Sarah re portfolio", "time": null, "unsure": ["Sarah", "nope"]},
              {"kind": "event", "text": "Dentist", "time": "11:30", "unsure": []},
              {"kind": "idea", "text": "Planner widget for Deck?", "time": null},
              {"kind": "note", "text": "Felt slow after lunch", "time": null},
              {"kind": "odd", "text": "Book MOT"},
              {"kind": "task", "text": ""}
            ]}
        """.trimIndent()
        val p = PageScan.parse(reply, today)!!
        assertEquals(today, p.date)
        assertEquals(listOf(ScanKind.DONE, ScanKind.TASK, ScanKind.EVENT, ScanKind.IDEA, ScanKind.NOTE, ScanKind.TASK), p.lines.map { it.kind })
        assertEquals(listOf("Sarah"), p.lines[1].unsure)
        assertEquals(LocalTime.of(11, 30), p.lines[2].time)
        assertNull(PageScan.parse("Sorry, I can't read that.", today))
    }

    @Test fun `date box is this year, or last year for a page well ahead`() {
        assertEquals(LocalDate.of(2026, 12, 7), PageScan.dateBox("07/12", today))
        assertEquals(LocalDate.of(2026, 3, 1), PageScan.dateBox("1.3", today))
        assertEquals(LocalDate.of(2025, 12, 30), PageScan.dateBox("30/12", LocalDate.of(2026, 1, 2)))
        assertNull(PageScan.dateBox("31/02", today))
        assertNull(PageScan.dateBox(null, today))
    }

    @Test fun `times in the usual shapes`() {
        assertEquals(LocalTime.of(14, 0), PageScan.time("14:00"))
        assertEquals(LocalTime.of(14, 0), PageScan.time("2pm"))
        assertEquals(LocalTime.of(9, 30), PageScan.time("9.30"))
        assertNull(PageScan.time("later"))
    }

    @Test fun `a cross ticks the matching open task`() {
        val open = listOf(TaskItem("- [ ] Bins out 📅 2026-12-07", "Bins out 📅 2026-12-07", today), TaskItem("- [ ] Book MOT", "Book MOT", null))
        assertEquals(open[0], PageScan.matchTask("Bins out", open))
        assertEquals(open[1], PageScan.matchTask("book mot!", open))
        assertNull(PageScan.matchTask("Gym", open))
    }

    @Test fun `lines already in the vault are spotted`() {
        val tasks = listOf("Book MOT ⏱ 30m", "Planner widget #idea")
        val events = listOf(AppEvent(today, "Dentist", LocalTime.of(11, 30)))
        val inbox = "- 📓 Notebook Mon 7 Dec\n  - Felt slow after lunch\n"
        assertTrue(PageScan.already(ScanLine(ScanKind.TASK, "Book MOT"), today, tasks, events, inbox))
        assertTrue(PageScan.already(ScanLine(ScanKind.IDEA, "Planner widget"), today, tasks, events, inbox))
        assertTrue(PageScan.already(ScanLine(ScanKind.EVENT, "Dentist"), today, tasks, events, inbox))
        assertFalse(PageScan.already(ScanLine(ScanKind.EVENT, "Dentist"), today.plusDays(1), tasks, events, inbox))
        assertTrue(PageScan.already(ScanLine(ScanKind.NOTE, "Felt slow after lunch"), today, tasks, events, inbox))
        assertFalse(PageScan.already(ScanLine(ScanKind.TASK, "Buy olive oil"), today, tasks, events, inbox))
    }

    @Test fun `ideas carry the idea tag and events keep their time`() {
        assertEquals("Planner widget #idea", PageScan.taskText(ScanLine(ScanKind.IDEA, "Planner widget")))
        assertEquals("Book MOT", PageScan.taskText(ScanLine(ScanKind.TASK, "Book MOT")))
        val e = PageScan.event(ScanLine(ScanKind.EVENT, "Gym w/ Dan", LocalTime.of(18, 0)), today)
        assertEquals(AppEvent(today, "Gym w/ Dan", LocalTime.of(18, 0), AppEvents.DEFAULT_MINUTES), e)
        assertNull(PageScan.event(ScanLine(ScanKind.EVENT, "Birthday"), today).minutes)
    }
}
