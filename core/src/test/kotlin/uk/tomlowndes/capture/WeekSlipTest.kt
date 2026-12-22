package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WeekSlipTest {
    private val thu = LocalDate.of(2026, 11, 12)
    private fun task(text: String, due: LocalDate?) = TaskItem("- [ ] #task $text", text, due)
    private fun bill(text: String, due: LocalDate) = TaskItem("- [ ] $text #bill 📅 $due", "$text #bill", due)
    private fun ev(title: String, start: String, end: String) =
        CalEvent("cal", title, java.time.LocalDateTime.parse(start), java.time.LocalDateTime.parse(end), false, null)


    @Test fun fullWeekAndNextWeek() {
        assertEquals(7, WeekSlip.build(thu, false, emptyList(), emptyList(), WeekOptions(skipPast = false)).days.size)
        val n = WeekSlip.build(thu, true, emptyList(), emptyList(), WeekOptions())
        assertEquals(LocalDate.of(2026, 11, 16), n.days.first().date)
        assertEquals(7, n.days.size)
        assertFalse(n.days.any { it.today })
        assertEquals("NEXT WEEK", n.title)
        assertEquals("Week 47", n.sub)
        assertEquals("16–22 Nov", WeekSlip.pickLabel(n.monday))
        assertEquals("30 Nov – 6 Dec", WeekSlip.pickLabel(LocalDate.of(2026, 11, 30)))
        assertTrue(WeekSlip.startsOnNext(LocalDate.of(2026, 11, 15)))
    }
}
