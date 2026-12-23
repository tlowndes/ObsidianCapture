package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class SortNotesTest {
    private val today = LocalDate.of(2026, 12, 22)

    private class Mem(private val files: Map<String, String>) {
        fun notes(): List<VaultNote> = files.keys.filter { !it.startsWith("99 - Meta/") }.map { VaultNote(it, 0L) }
        fun read(path: String): String? = files[path]
    }

    private fun q(m: Mem, tab: SortTab, seen: Set<String> = emptySet()) = SortNotes.queue(m.notes(), m::read, tab, today, seen)

    @Test fun readLaterQueueIsInboxNotes() {
        val v = Mem(mapOf(
            "01 - Inbox/Clip.md" to "Some article text",
            "05 - Resources/Garden.md" to "#garden text",
        ))
        val q = q(v, SortTab.READ_LATER)
        assertEquals(listOf("01 - Inbox/Clip.md"), q.map { it.path })
    }

    @Test fun quickTaskIsNeverQueued() {
        val m = Mem(mutableMapOf(
            "01 - Inbox/⚡ Quick Task.md" to "- [ ] #task Garage #home",
            "01 - Inbox/Idea.md" to "A thought #idea",
        ))
        val paths = q(m, SortTab.READ_LATER).map { it.path }
        assertEquals(listOf("01 - Inbox/Idea.md"), paths)
    }

    @Test fun oldAndUntaggedTabs() {
        val v = Mem(mapOf(
            "05 - Resources/Old.md" to "---\ncreated: 2025-01-01\n---\nOld body",
            "05 - Resources/Tagged.md" to "New body #garden",
            "05 - Resources/Plain.md" to "Plain note",
        ))
        assertEquals(listOf("05 - Resources/Old.md"), q(v, SortTab.OLD).map { it.path })
        val untagged = q(v, SortTab.NO_TAGS).map { it.path }.toSet()
        assertEquals(setOf("05 - Resources/Old.md", "05 - Resources/Plain.md"), untagged)
    }

    @Test fun metaAndSeenAreLeftOut() {
        val v = Mem(mapOf(
            "99 - Meta/Chores.md" to "chores",
            "05 - Resources/Seen.md" to "plain",
            "05 - Resources/Kept.md" to "plain",
        ))
        val q = q(v, SortTab.NO_TAGS, setOf("05 - Resources/Seen.md"))
        assertEquals(listOf("05 - Resources/Kept.md"), q.map { it.path })
    }

    @Test fun keptOldNoteComesBackAfterAYear() {
        val files = mapOf("05 - Resources/Old.md" to "---\ncreated: 2024-01-01\n---\nOld body")
        val m = Mem(files)
        val kept = mapOf("05 - Resources/Old.md" to LocalDate.of(2026, 6, 1))
        assertEquals(emptyList<String>(), SortNotes.queue(m.notes(), m::read, SortTab.OLD, today, emptySet(), kept).map { it.path })
        val later = mapOf("05 - Resources/Old.md" to LocalDate.of(2025, 6, 1))
        assertEquals(listOf("05 - Resources/Old.md"), SortNotes.queue(m.notes(), m::read, SortTab.OLD, today, emptySet(), later).map { it.path })
    }

    @Test fun suggestsFolderFromWords() {
        assertEquals("05 - Resources/Garden", SortNotes.suggestFolder("Garden budget", "", listOf("05 - Resources/Garden", "02 - Area/Home")))
        assertEquals(null, SortNotes.suggestFolder("Kalsi quote", "", listOf("05 - Resources/Garden")))
    }

    @Test fun addsBacklinkUnderLinks() {
        assertEquals("Body\n\n## Links\n- [[Garden]]\n", SortNotes.addBacklink("Body", "Garden"))
        assertEquals("## Links\n- [[A]]\n- [[B]]\n", SortNotes.addBacklink("## Links\n- [[A]]\n", "B"))
        assertEquals("## Links\n- [[A]]\n", SortNotes.addBacklink("## Links\n- [[A]]\n", "A"))
    }

    @Test fun keepRoundTrips() {
        val json = SortNotes.withKept(null, "05 - Resources/Old.md", today)
        assertEquals(mapOf("05 - Resources/Old.md" to today), SortNotes.kept(json))
    }
}
