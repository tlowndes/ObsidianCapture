package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class WatchSnapshotTest {
    private val zone = ZoneId.of("Europe/London")
    private val today: LocalDate = LocalDate.of(2026, 12, 18)
    private val now: LocalDateTime = today.atTime(10, 8)

    @Test fun roundTripsThroughJson() {
        val snap = WatchSnapshot(
            builtAt = 1L,
            events = listOf(WatchSnapshot.WatchEvent("Dentist", 1000L, false)),
            tasks = listOf("Call Dad"),
            rail = listOf(WatchSnapshot.WatchJob("HOM 042", "Hall bulb", "TODAY")),
            pad = listOf(WatchSnapshot.WatchPad("Keys", "🔑 Keys", true)),
        )
        assertEquals(snap, WatchSnapshot.fromJson(snap.toJson()))
    }

    @Test fun oldSnapshotWithoutPadStillReads() {
        val old = """{"builtAt":1,"events":[],"tasks":[],"rail":[]}"""
        assertEquals(emptyList<WatchSnapshot.WatchPad>(), WatchSnapshot.fromJson(old)?.pad)
    }

    @Test fun badJsonGivesNull() {
        assertNull(WatchSnapshot.fromJson("not json"))
    }

    @Test fun buildKeepsOnlyTodaysTasksAndUpNextEvents() {
        val events = listOf(
            CalEvent("c", "Dentist", today.atTime(14, 30), today.atTime(15, 0), false),
            CalEvent("c", "Gone", today.atTime(8, 0), today.atTime(9, 0), false),
        )
        val tasks = listOf(
            TaskItem("- [ ] Call Dad 📅 2026-12-18", "Call Dad", today),
            TaskItem("- [ ] Later thing 📅 2027-01-02", "Later thing", today.plusDays(15)),
        )
        val snap = WatchSnapshot.build(now, today, events, tasks, zone)
        assertEquals(listOf("Dentist"), snap.events.map { it.title })
        assertEquals(listOf("Call Dad"), snap.tasks)
        assertEquals(today.atTime(14, 30).atZone(zone).toInstant().toEpochMilli(), snap.events.single().startMillis)
    }
}
