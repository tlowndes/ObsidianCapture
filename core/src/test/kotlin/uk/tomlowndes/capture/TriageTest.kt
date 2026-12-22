package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TriageTest {
    private val today = LocalDate.of(2026, 12, 22)

    @Test fun oldAfterAYear() {
        assertTrue(Triage.isOld(LocalDate.of(2025, 12, 1), today))
        assertFalse(Triage.isOld(LocalDate.of(2025, 12, 30), today))
        assertFalse(Triage.isOld(null, today))
    }

    @Test fun untaggedAndTags() {
        assertTrue(Triage.isUntagged("Just words, no tags"))
        assertFalse(Triage.isUntagged("Notes #garden here"))
        assertEquals(setOf("garden", "budget"), Triage.tags("#Garden and #budget-plan"))
    }

    @Test fun metaFolderIsNotTriaged() {
        assertFalse(Triage.isTriageable("99 - Meta/Chores.md"))
        assertTrue(Triage.isTriageable("05 - Resources/Home/Budget.md"))
    }

    @Test fun suggestsTagsByFolderThenWords() {
        val s = Triage.suggestTags("Garden budget", "Set a cap for the garden", listOf("garden", "budget", "cars"), listOf("garden"))
        assertEquals(listOf("garden", "budget"), s)
    }

    @Test fun findsBacklinks() {
        val notes = mapOf(
            "02 - Area/Home/Home Log.md" to "See [[Garden budget]] and [[Other|alias]]",
            "03 - Projects/Garden budget.md" to "self [[Garden budget]]",
            "05 - Resources/Shopping.md" to "nothing here",
        )
        assertEquals(listOf("Home Log"), Triage.linkedFrom("03 - Projects/Garden budget.md", notes))
    }

    @Test fun backlinkLineUsesNoteName() {
        assertEquals("- [[Garden budget]]", Triage.backlinkLine("03 - Projects/Garden budget.md"))
    }
}
