package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class TaskViewsTest {
    private val today = LocalDate.of(2026, 10, 25) // a Sunday
    private fun task(line: String) = TaskNote.parse(line)!!

    @Test fun `tags leave out #task and are lower case`() {
        assertEquals(listOf("#home", "#learning"), TaskViews.tags(task("- [ ] #task Fix shed #Home #learning")))
    }

    @Test fun `work tags put a task on the work side`() {
        assertTrue(TaskViews.isWork(task("- [ ] #task Tailor CV #jobs")))
        assertFalse(TaskViews.isWork(task("- [ ] #task Bins out #home")))
    }

    @Test fun `filters combine tag, side, length and search`() {
        val t = task("- [ ] #task Reply to Sam #home ⏱ 5m")
        assertTrue(TaskViews.matches(t, "#home", TaskFilter.SHORT, "sam"))
        assertFalse(TaskViews.matches(t, "#jobs", null))
        assertFalse(TaskViews.matches(t, null, TaskFilter.WORK))
        assertFalse(TaskViews.matches(task("- [ ] #task Long one ⏱ 40m"), null, TaskFilter.SHORT))
    }

    @Test fun `tomorrow goes in This week and undated in Later`() {
        assertEquals(TaskGroup.WEEK, TaskViews.groupOf(today.plusDays(1), today))
        assertEquals(TaskGroup.LATER, TaskViews.groupOf(null, today))
        assertEquals(TaskGroup.LATER, TaskViews.groupOf(today.plusDays(2), today)) // next week
        assertEquals(TaskGroup.OVERDUE, TaskViews.groupOf(today.minusDays(3), today))
    }

    @Test fun `top tags are the most used`() {
        val ts = listOf(task("- [ ] #task a #home"), task("- [ ] #task b #home #jobs"), task("- [ ] #task c #bill"))
        assertEquals(listOf("#home", "#bill"), TaskViews.topTags(ts, 2))
    }



    @Test fun `undated ideas get their own group and marks`() {
        val today = LocalDate.of(2026, 11, 17)
        val idea = TaskItem(text = "Stamp card #idea", due = null, raw = "- [ ] #task Stamp card #idea")
        val dated = TaskItem(text = "Case study #idea", due = today, raw = "- [ ] #task Case study #idea 📅 2026-11-17")
        val explore = TaskItem(text = "Free ID #explore", due = null, raw = "- [ ] #task Free ID #explore")
        assertEquals(TaskGroup.IDEAS, TaskViews.groupFor(idea, today))
        assertEquals(TaskGroup.TODAY, TaskViews.groupFor(dated, today))
        assertEquals(TaskGroup.LATER, TaskViews.groupFor(explore, today))
        assertEquals("!", TaskViews.kindMark(idea))
        assertEquals("?", TaskViews.kindMark(explore))
    }
}
