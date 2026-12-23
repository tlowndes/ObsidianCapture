package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

/** Ticked tasks moving from Quick Task to their month's note, and back. */
class TaskArchiveTest {
    @get:Rule val tmp = TemporaryFolder()
    private val today = LocalDate.now()
    private val root get() = File(tmp.root, "vault")
    private val note get() = File(root, VaultTasks.QUICK_TASK)
    private val month get() = File(root, TaskArchive.pathFor(today))

    /** Refuses writes to [stuck], as when a note can't be saved. */
    private class Stubborn(private val real: Vault) : Vault by real {
        var stuck: String? = null
        override fun writeOnce(path: String, text: String) { if (path == stuck) error("Cannot write"); real.writeOnce(path, text) }
    }

    private val start = """
        ---
        AutoNoteMover: disable
        ---
        ## Active
        - [ ] #task Sort shelves
            - [ ] Clear a walkway
            - [x] Buy boxes ✅ 2026-11-01
        - [ ] #task Bins 🔁 every week 📅 2026-12-20
        - [ ] #task Call mum

        ## Archive

        - [x] #task Old one ✅ 2026-11-12
    """.trimIndent() + "\n"

    @Before fun setUp() { note.parentFile.mkdirs(); note.writeText(start) }

    private fun writer(v: Vault = FileVault(root)) = VaultWriter(v, tickFile = File(tmp.root, "ticks.txt"))
    private fun open(w: VaultWriter, text: String) = w.listQuickTasks().first { it.text == text }

    @Test fun `a tick leaves Quick Task for its month's note, sub-tasks and all`() {
        val w = writer()
        w.completeTask(open(w, "Sort shelves"))
        assertFalse(note.readText().contains("Sort shelves") || note.readText().contains("walkway"))
        val text = month.readText()
        assertTrue(text.startsWith("---\ntype: task-archive\nmonth: ${today.toString().take(7)}\nAutoNoteMover: disable\n---\n# Done tasks · "))
        assertTrue(text.contains("\n\n- [x] #task Sort shelves ✅ $today\n    - [x] Clear a walkway ✅ $today\n    - [x] Buy boxes ✅ 2026-11-01\n"))
        // The next tick goes above it, in the same note.
        w.completeTask(open(w, "Call mum"))
        assertEquals(1, month.parentFile.list()!!.size)
        assertTrue(month.readText().let { it.indexOf("Call mum") in 1 until it.indexOf("Sort shelves") })
    }

    @Test fun `undo puts the note back exactly and takes the archived copy away`() {
        val w = writer()
        for (name in listOf("Sort shelves", "Bins", "Call mum")) {
            val t = open(w, name)
            w.restoreTask(t, w.completeTask(t))
            assertEquals(start, note.readText())
            assertFalse(month.readText().contains("- ["))
        }
    }

    @Test fun `a repeat leaves its next date open, and un-ticking takes that away`() {
        val w = writer()
        w.completeTask(open(w, "Bins"))
        assertTrue(open(w, "Bins").due!!.isAfter(LocalDate.of(2026, 12, 20)))
        w.untickTask(w.listTaskLists().done.first { it.text == "Bins" })
        assertEquals(start, note.readText())
        assertFalse(month.readText().contains("Bins"))
    }

    @Test fun `done list and week count hold both the archive and older ticks, and older ticks still un-tick`() {
        val w = writer()
        w.completeTask(open(w, "Call mum"))
        assertEquals(listOf("Call mum", "Old one"), w.listTaskLists().done.map { it.text })
        assertEquals(listOf("Call mum"), WeeklyReview.done(FileVault(root), today).map { it.text })
        w.untickTask(w.listTaskLists().done.last())
        assertTrue(w.listQuickTasks().any { it.text == "Old one" })
        assertEquals(listOf("Call mum"), w.listTaskLists().done.map { it.text })
    }

    @Test fun `if Quick Task can't be saved the task stays open and isn't archived`() {
        val v = Stubborn(FileVault(root))
        val w = writer(v)
        v.stuck = VaultTasks.QUICK_TASK
        assertThrows(IllegalStateException::class.java) { w.completeTask(open(w, "Call mum")) }
        assertEquals(start, note.readText())
        assertFalse(month.readText().contains("Call mum"))
        assertTrue(w.ticks().isEmpty())
    }

    @Test fun `if the archive can't be saved the task stays open`() {
        val v = Stubborn(FileVault(root))
        val w = writer(v)
        v.stuck = TaskArchive.pathFor(today)
        assertThrows(IllegalStateException::class.java) { w.completeTask(open(w, "Call mum")) }
        assertEquals(start, note.readText())
    }

    @Test fun `a task that changed in Obsidian is refused before anything is written`() {
        val w = writer()
        val stale = open(w, "Call mum").let { it.copy(raw = it.raw + " 📅 2026-12-01") }
        assertThrows(IllegalStateException::class.java) { w.completeTask(stale) }
        assertEquals(start, note.readText())
        assertFalse(month.exists())
    }

    @Test fun `ticking from a query in a note archives too`() {
        val v = FileVault(root)
        val raw = "- [ ] #task Call mum"
        TaskArchive.complete(v, raw, TaskNote.completion(raw, today, true)) { VaultIo.edit(v, VaultTasks.QUICK_TASK, change = it) }
        assertTrue(month.readText().contains("- [x] #task Call mum ✅ $today"))
    }

    @Test fun `several ticks from another device don't look like lost tasks`() {
        val dir = File(tmp.root, "qt")
        note.writeText("## Active\n- [ ] #task A\n- [ ] #task B\n- [ ] #task C\n- [ ] #task D\n")
        val here = VaultWriter(FileVault(root), guardDir = dir)
        assertNull(here.quickAlert())
        val other = VaultWriter(FileVault(root))
        listOf("A", "B", "C").forEach { other.completeTask(open(other, it)) }
        assertNull(here.quickAlert())
        // Really gone is still caught.
        note.writeText("## Active\n- [ ] #task A\n- [ ] #task E\n- [ ] #task F\n- [ ] #task G\n")
        assertNull(here.quickAlert())
        note.writeText("## Active\n- [ ] #task Z\n- [ ] #task Y\n")
        assertEquals(listOf("E", "F", "G"), here.quickAlert()!!.missing)
    }
}
