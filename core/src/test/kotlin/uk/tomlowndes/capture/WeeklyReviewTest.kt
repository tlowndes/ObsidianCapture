package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

class WeeklyReviewTest {
    @get:Rule val tmp = TemporaryFolder()
    private val today = LocalDate.of(2026, 10, 25) // Sunday
    private fun task(line: String) = TaskNote.parse(line)!!

    @Test fun `done tasks this week are read with their dates`() {
        val lines = listOf(
            "- [x] #task Bins out ✅ 2026-10-21",
            "- [x] #task Old thing ✅ 2026-10-01",
            "- [x] Not a vault task ✅ 2026-10-22",
            "- [ ] #task Still open 📅 2026-10-20"
        )
        assertEquals(listOf(DoneTask("Bins out", LocalDate.of(2026, 10, 21), "a.md")), WeeklyReview.doneIn(lines, "a.md", today.minusDays(6)))
    }


    @Test fun `drop marks cancelled and keeps the line`() {
        assertEquals("- [-] #task Fix the gate 📅 2026-10-02 ❌ 2026-10-25", WeeklyReview.cancelled("- [ ] #task Fix the gate 📅 2026-10-02", today))
    }

    @Test fun `done tasks are found in the vault`() {
        File(tmp.root, "Projects").mkdirs()
        File(tmp.root, "Projects/House.md").writeText("- [x] #task Paint door ✅ ${today.minusDays(1)}\n")
        assertEquals(listOf("Paint door"), WeeklyReview.done(FileVault(tmp.root), today).map { it.text })
    }

    @Test fun `done tasks come from the ticked lists without a vault read`() {
        val ticked = listOf(
            "- [x] #task Bins out ✅ 2026-10-21",
            "- [x] #task Paint door ✅ 2026-10-24",
            "- [x] #task Old thing ✅ 2026-10-01",
            "- [x] Quick one, no tag ✅ 2026-10-23",
            "- [x] #task No date",
        ).map { TaskNote.parseDone(it)!!.copy(path = "a.md") }
        assertEquals(
            listOf(DoneTask("Paint door", LocalDate.of(2026, 10, 24), "a.md"), DoneTask("Bins out", LocalDate.of(2026, 10, 21), "a.md")),
            WeeklyReview.doneFrom(ticked, today)
        )
    }
}
