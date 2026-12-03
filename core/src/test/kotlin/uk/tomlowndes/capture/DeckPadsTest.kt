package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class DeckPadsTest {
    private val now = LocalDateTime.of(2026, 12, 3, 7, 35) // a Thursday

    private fun ev(title: String, start: LocalDateTime, mins: Long = 60, allDay: Boolean = false) =
        CalEvent("c", title, start, if (allDay) start.plusDays(1) else start.plusMinutes(mins), allDay)

    @Test fun `up next takes the next three, soonest first, and drops finished ones`() {
        val all = listOf(
            ev("Done", now.minusHours(2)),
            ev("Dinner", now.plusDays(1).withHour(19).withMinute(30)),
            ev("Call", now.withHour(9).withMinute(30)),
            ev("Dentist", now.withHour(13)),
            ev("Later", now.plusDays(2)),
        )
        assertEquals(listOf("Call", "Dentist", "Dinner"), UpNext.events(all, now).map { it.title })
    }

    @Test fun `up next keeps today's all-day event first and stops after a week`() {
        val all = listOf(
            ev("Call", now.withHour(9)),
            ev("Birthday", now.toLocalDate().atStartOfDay(), allDay = true),
            ev("Far", now.plusDays(9)),
        )
        assertEquals(listOf("Birthday", "Call"), UpNext.events(all, now).map { it.title })
    }

    @Test fun `an event on now still shows`() {
        val all = listOf(ev("Meeting", now.minusMinutes(10)))
        assertEquals(listOf("Meeting"), UpNext.events(all, now).map { it.title })
        assertEquals("now", UpNext.soon(all[0], now))
    }

    @Test fun `when lines say today, tomorrow or the day`() {
        assertEquals("09:30" to "today", UpNext.whenLines(ev("a", now.withHour(9).withMinute(30)), now))
        assertEquals("Tmrw" to "19:30", UpNext.whenLines(ev("b", now.plusDays(1).withHour(19).withMinute(30)), now))
        assertEquals("Sat" to "all day", UpNext.whenLines(ev("c", now.plusDays(2).toLocalDate().atStartOfDay(), allDay = true), now))
    }

    @Test fun `soon counts down within two hours`() {
        assertEquals("in 1h 55m", UpNext.soon(ev("a", now.plusMinutes(115)), now))
        assertEquals("in 50m", UpNext.soon(ev("a", now.plusMinutes(50)), now))
        assertEquals("in 2h", UpNext.soon(ev("a", now.plusMinutes(120)), now))
        assertNull(UpNext.soon(ev("a", now.plusMinutes(121)), now))
    }

    @Test fun `launch pad only near leave-by, matching Hangar`() {
        val by = now.withHour(8).withMinute(40)
        assertNull(DeckPad.which(now.withHour(5), by))
        assertNull(DeckPad.which(now, null))
        assertEquals(DeckPad.Pad.LAUNCH, DeckPad.which(by.minusMinutes(DeckPad.SHOW_BEFORE), by))
        assertEquals(DeckPad.Pad.LAUNCH, DeckPad.which(by.plusMinutes(DeckPad.SHOW_AFTER), by))
        assertNull(DeckPad.which(by.plusMinutes(DeckPad.SHOW_AFTER + 1), by))
        // Night Pad is a step inside Shut down, so a leave time that has passed does not bring an evening card.
        assertNull(DeckPad.which(now.withHour(21), null))
        assertNull(DeckPad.which(now.withHour(21), by))
    }

    @Test fun `launch pad stays a little after you should have left`() {
        val by = now.withHour(14)
        assertNull(DeckPad.which(now.withHour(13), by))
        assertEquals(DeckPad.Pad.LAUNCH, DeckPad.which(by.minusMinutes(20), by))
        assertEquals(DeckPad.Pad.LAUNCH, DeckPad.which(by.plusMinutes(10), by))
        assertNull(DeckPad.which(by.plusMinutes(20), by))
        assertNull(DeckPad.which(now.withHour(9), now.withHour(8)))
    }

    @Test fun `pads switched off in Hangar don't show`() {
        val by = now.withHour(8)
        assertNull(DeckPad.which(by.minusMinutes(10), by, launch = false))
        assertNull(DeckPad.which(now.withHour(21), null, night = false))
    }

    @Test fun `launch headline`() {
        assertEquals("25 min until you leave", DeckPad.launchHeadline(Timing(25, 0, null)))
        assertEquals("Running 5 min late", DeckPad.launchHeadline(Timing(0, 5, null)))
        assertEquals("Ready for the day", DeckPad.launchHeadline(Timing(null, 0, null)))
        assertEquals("Leave in 3h", DeckPad.launchHeadline(Timing(180, 0, null)))
    }

    @Test fun `kit chip note for a half-packed list`() {
        val p = PackList("Packing", "🧳", PackKind.PACK, listOf(PackSection("Clothes", listOf(
            PackItem("👕", "Tops", done = true), PackItem("🧦", "Socks"), PackItem("👖", "Jeans"),
        ))))
        assertEquals("2 left", DeckPad.listNote(p, listOf(p), LocalDate.of(2026, 12, 3)))
        val fresh = p.copy(sections = listOf(PackSection("Clothes", listOf(PackItem("🧦", "Socks")))))
        assertNull(DeckPad.listNote(fresh, listOf(fresh), LocalDate.of(2026, 12, 3)))
    }
}
