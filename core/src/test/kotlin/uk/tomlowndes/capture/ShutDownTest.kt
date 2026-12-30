package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ShutDownTest {
    private val tue = LocalDate.of(2026, 12, 22)
    private val sun = LocalDate.of(2026, 12, 27)
    private fun task(text: String, due: LocalDate?) =
        TaskItem(text, "- [ ] #task $text" + (due?.let { " 📅 $it" } ?: ""), due, null, "a.md")

    @Test fun alwaysEndsOnTomorrow() {
        assertEquals(listOf(ShutStep.LEFT, ShutStep.CHECK_IN, ShutStep.TOMORROW), ShutDown.steps(tue, false))
        assertEquals(listOf(ShutStep.LEFT, ShutStep.TOMORROW), ShutDown.steps(tue, true))
        assertEquals(listOf(ShutStep.LEFT, ShutStep.TOMORROW, ShutStep.RECEIPT), ShutDown.steps(tue, true, receipt = true))
        assertEquals(listOf(ShutStep.LEFT, ShutStep.CHECK_IN, ShutStep.WEEK, ShutStep.TOMORROW), ShutDown.steps(sun, false))
    }

    @Test fun leftIsTodayOnly() {
        val a = task("Tidy case study", tue)
        val tasks = listOf(a, task("Late one", tue.minusDays(2)), task("No date", null), task("Later", tue.plusDays(1)))
        assertEquals(listOf(a), ShutDown.left(tasks, tue))
    }

    @Test fun wordsForWhereATaskGoes() {
        assertEquals("Tomorrow", ShutDown.word(ShutMove(tue.plusDays(1)), tue))
        assertEquals("Mon 28", ShutDown.word(ShutMove(LocalDate.of(2026, 12, 28)), tue))
        assertEquals("Drop", ShutDown.word(ShutMove(null, drop = true), tue))
        assertEquals("No date", ShutDown.word(ShutMove(null), tue))
        assertEquals(6, ShutDown.days(tue).size)
        assertEquals(tue.plusDays(1), ShutDown.days(tue).first())
    }

    @Test fun buttonSaysWhatItDoes() {
        assertEquals("Move them and carry on", ShutDown.button(3, 1))
        assertEquals("Move it and carry on", ShutDown.button(1, 0))
        assertEquals("Drop it and carry on", ShutDown.button(0, 1))
        assertEquals("Drop them and carry on", ShutDown.button(0, 2))
        assertEquals("Carry on", ShutDown.button(0, 0))
    }

    @Test fun firstPickIsTonightsChoiceThenWhatsDue() {
        val tomorrow = tue.plusDays(1)
        val a = task("Book MOT", tomorrow); val b = task("Tidy images", tomorrow)
        assertEquals(b, ShutDown.firstPick(listOf(a, b), listOf(DayQueue.key(b)), tomorrow))
        assertEquals(a, ShutDown.firstPick(listOf(a, b), emptyList(), tomorrow))
        assertNull(ShutDown.firstPick(listOf(task("Undated", null)), emptyList(), tomorrow))
    }

    @Test fun skyInAFewWords() {
        fun trip(low: Int?, rain: Int) = Trip(null, null, null, null, null, rain, low)
        assertEquals("4°, dry", ShutDown.sky(trip(4, 10)))
        assertEquals("4°, rain likely", ShutDown.sky(trip(4, 80)))
        assertNull(ShutDown.sky(trip(null, 0)))
    }

    @Test fun leavingCardWords() {
        assertEquals("Dentist. Leave in 10 min", DeckPad.leavingHeadline("Dentist", Timing(10, 0, null)))
        assertEquals("Dentist. Time to go", DeckPad.leavingHeadline("Dentist", Timing(0, 0, null)))
        assertEquals("Dentist. 5 min late", DeckPad.leavingHeadline("Dentist", Timing(0, 5, null)))
        assertEquals("Leave in 3 min", DeckPad.leavingHeadline(null, Timing(3, 0, null)))
    }

    @Test fun getReadyWords() {
        fun line(g: KitGroup, n: String) = DeckPad.nightLine(NightItem(g, KitItem("", n)))
        assertEquals("Put phone on charge", line(KitGroup.CHARGE, "Phone"))
        assertEquals("Pack headphones", line(KitGroup.BAG, "Headphones"))
        assertEquals("Lay out warm coat", line(KitGroup.WEAR, "Warm coat"))
    }

    @Test fun tomorrowsPickIsReadyInTheMorning() {
        val json = DeckConfig.withPicks(DeckConfig.withDone(null, "shutDownOn", tue), tue.plusDays(1), listOf("book mot"))
        val day = DeckConfig.dayDone(json)
        assertEquals(listOf("book mot"), day.picks(tue.plusDays(1)))
        // The Deck still asks in the morning; the pick only starts ticked.
        assertFalse(day.planned(tue.plusDays(1)))
    }

    @Test fun planStaysSavedForWindowsButIsNotOnThePhone() {
        val saved = listOf(HangarTool.LAUNCH_PAD, HangarTool.PLAN, HangarTool.DID_I)
        val shown = Hangar.onPhone(saved)
        assertFalse(HangarTool.PLAN in shown)
        assertEquals(listOf(HangarTool.DID_I, HangarTool.PLAN, HangarTool.LAUNCH_PAD), Hangar.fromPhone(shown.reversed(), saved))
        assertEquals(shown, Hangar.fromPhone(shown, shown))
        assertEquals(listOf(HangarTool.PLAN), Hangar.fromPhone(emptyList(), saved))
    }
}
