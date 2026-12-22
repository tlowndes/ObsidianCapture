package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** daily-flow-v2: what you picked comes first, and late tasks never jump in front of it. */
class DayQueueTest {
    private val today = LocalDate.of(2026, 12, 22)
    private fun task(line: String) = TaskNote.parse(line)!!

    private val lamp = task("- [ ] #task Return Argos lamp #errand ⏱ 15m 📅 2026-12-13")
    private val cv = task("- [ ] #task Send CV to Monzo #jobs ⏱ 30m 📅 2026-12-22")
    private val images = task("- [ ] #task Tidy case study images #jobs ⏱ 45m 📅 2026-12-22")
    private val mot = task("- [ ] #task Book MOT #car ⏱ 10m 📅 2026-12-22")
    private val wrap = task("- [ ] #task Wrap presents 📅 2026-12-24")
    private val undated = task("- [ ] #task Learn Rive basics")
    private val bill = task("- [ ] Council tax £128 #bill #task 📅 2026-12-20")
    private val all = listOf(undated, lamp, mot, images, wrap, bill, cv)
    private val picks = listOf(cv, images).map { DayQueue.key(it) }

    @Test fun `the first pick is Now, ahead of a late task`() {
        val q = DayQueue.of(all, picks, today)
        assertEquals(cv, q.now)
        assertEquals(listOf(images, mot), q.then)
        assertEquals("1 of 2", q.placeLabel)
        assertEquals(1, q.slipped) // the lamp; the bill has its own row
    }

    @Test fun `ticking the first pick brings up the second`() {
        val q = DayQueue.of(all - cv, picks, today)
        assertEquals(images, q.now)
        assertEquals("2 of 2", q.placeLabel)
    }

    @Test fun `once the picks are done, the rest of today follows without a place`() {
        val q = DayQueue.of(all - cv - images, picks, today)
        assertEquals(mot, q.now)
        assertNull(q.placeLabel)
    }

    @Test fun `with today finished there is no Now, even with late and later tasks about`() {
        val q = DayQueue.of(listOf(lamp, wrap, undated), picks, today)
        assertNull(q.now)
        assertEquals(1, q.slipped)
    }

    @Test fun `Not now sets a task aside and counts it`() {
        val q = DayQueue.of(all, picks, today, skipped = setOf(cv.raw))
        assertEquals(images, q.now)
        assertEquals(1, q.aside)
        assertTrue(cv !in q.then)
    }

    @Test fun `a pick moved to another day stops counting`() {
        val moved = task("- [ ] #task Send CV to Monzo #jobs ⏱ 30m 📅 2026-12-23")
        val q = DayQueue.of(all - cv + moved, picks, today)
        assertEquals(images, q.now)
        assertEquals(1, q.picks)
        assertNull(q.placeLabel)
    }

    @Test fun `a pick is still found once it gets a date, an estimate or a ticket id`() {
        val before = task("- [ ] #task Send CV to Monzo #jobs")
        assertEquals(DayQueue.key(before), DayQueue.key(cv))
        assertEquals(DayQueue.key(before), DayQueue.key(task("- [ ] #task Send CV to Monzo #jobs 🆔 fd12ab 📅 2026-12-22")))
    }

    @Test fun `low energy brings short tasks forward and hides nothing`() {
        val q = DayQueue.of(all, picks, today, maxMinutes = 15)
        assertEquals(mot, q.now)
        assertEquals(listOf(cv, images), q.then)
    }

    @Test fun `the pick card offers today first, then late, this week, undated`() {
        assertEquals(setOf(cv, images, mot), DayQueue.choices(all, today).take(3).toSet())
        assertEquals(listOf(lamp, wrap, undated), DayQueue.choices(all, today).drop(3))
    }

    @Test fun `the widget falls back to the next step when today is empty`() {
        assertEquals(cv, DayQueue.next(all, picks, today))
        assertEquals(lamp, DayQueue.next(listOf(lamp, wrap), picks, today))
    }

    @Test fun `picks are kept for their day only, and other settings stay`() {
        val json = DeckConfig.withPicks("""{"hangar":"inbox","plannedOn":"2026-12-22"}""", today, picks)
        val d = DeckConfig.dayDone(json)
        assertTrue(d.planned(today))
        assertEquals(picks, d.picks(today))
        assertEquals(emptyList<String>(), d.picks(today.plusDays(1)))
        assertEquals("inbox", DeckConfig.hangar(json))
    }
}
