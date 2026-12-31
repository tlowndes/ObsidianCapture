package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FinderTest {
    @Test fun `blank query finds nothing`() {
        assertTrue(Finder.tools("  ").isEmpty())
        assertTrue(Finder.tasks(emptyList(), "").isEmpty())
    }

    @Test fun `tools match by label or hidden words, every word must match`() {
        assertEquals(Sub.LAUNCH_PAD, Finder.tools("pocket").single().sub)
        assertEquals(listOf("Print"), Finder.tools("printer").map { it.label })
        assertEquals(listOf("Ticket Rail"), Finder.tools("rail ticket").map { it.label })
        assertTrue(Finder.tools("pocket printer").isEmpty())
    }

    @Test fun `settings has no page, it opens Settings`() {
        assertEquals(null, Finder.tools("text size").single().sub)
    }

    @Test fun `tasks match on text, case blind`() {
        val tasks = listOf(
            TaskItem(raw = "- [ ] Send CV to Monzo", text = "Send CV to Monzo", due = null),
            TaskItem(raw = "- [ ] Buy milk", text = "Buy milk", due = null),
        )
        assertEquals(listOf("Send CV to Monzo"), Finder.tasks(tasks, "MONZO").map { it.text })
        val loan = TaskNote.parse("- [ ] #task #lent Drill to Sam (lent 2026-12-31) 📅 2027-01-31")!!
        assertEquals(listOf(loan), Finder.tasks(tasks + loan, "who's got"))
    }
}
