package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TriageRulesTest {
    private val today = LocalDate.of(2026, 12, 22)

    @Test fun oldAfterAYear() {
        assertTrue(TriageRules.isOld(LocalDate.of(2025, 12, 1), today))
        assertFalse(TriageRules.isOld(LocalDate.of(2025, 12, 30), today))
        assertFalse(TriageRules.isOld(null, today))
    }

    @Test fun untaggedAndTags() {
        assertTrue(TriageRules.isUntagged("Just words, no tags"))
        assertFalse(TriageRules.isUntagged("Notes #garden here"))
        assertEquals(setOf("garden", "budget-plan"), TriageRules.tags("#Garden and #budget-plan"))
    }

    @Test fun metaFolderIsNotTriaged() {
        assertFalse(TriageRules.isTriageable("99 - Meta/Chores.md"))
        assertTrue(TriageRules.isTriageable("05 - Resources/Home/Budget.md"))
    }

    @Test fun suggestsTagsByFolderThenWords() {
        val s = TriageRules.suggestTags("Garden budget", "Set a cap for the garden", listOf("garden", "budget", "cars"), listOf("garden"))
        assertEquals(listOf("garden", "budget"), s)
    }

    @Test fun findsBacklinks() {
        val notes = mapOf(
            "02 - Area/Home/Home Log.md" to "See [[Garden budget]] and [[Other|alias]]",
            "03 - Projects/Garden budget.md" to "self [[Garden budget]]",
            "05 - Resources/Shopping.md" to "nothing here",
        )
        assertEquals(listOf("Home Log"), TriageRules.linkedFrom("03 - Projects/Garden budget.md", notes))
    }

    @Test fun backlinkLineUsesNoteName() {
        assertEquals("- [[Garden budget]]", TriageRules.backlinkLine("03 - Projects/Garden budget.md"))
    }
}
