package uk.tomlowndes.capture

import java.time.LocalDate

/**
 * Skip on Ticket Rail (rail-skip-printed-v1): tasks taken out of today's morning run and the Print bar without a
 * ticket. A skip lasts for the day it was made; a task still open tomorrow comes back. Kept on the phone as text:
 * the day on the first line, then one task per line by its note and words.
 */
object RailSkips {
    /** A task's skip key: its note and its line without the box, id or done date. */
    fun key(t: TaskItem): String = t.path + "\t" + TicketRail.body(t.raw)

    /** Today's skipped keys from [saved]; a list from another day counts as empty. */
    fun parse(saved: String?, today: LocalDate): Set<String> {
        val lines = saved?.lines()?.filter { it.isNotBlank() } ?: return emptySet()
        if (lines.firstOrNull() != today.toString()) return emptySet()
        return lines.drop(1).toSet()
    }

    fun format(keys: Set<String>, today: LocalDate): String = (listOf(today.toString()) + keys.sorted()).joinToString("\n")

    fun isSkipped(t: TaskItem, keys: Set<String>): Boolean = key(t) in keys

    /** [open] without the tasks skipped today. */
    fun without(open: List<TaskItem>, keys: Set<String>): List<TaskItem> =
        if (keys.isEmpty()) open else open.filter { key(it) !in keys }

    /** The tasks in [open] that are skipped today, each once. */
    fun skipped(open: List<TaskItem>, keys: Set<String>): List<TaskItem> =
        if (keys.isEmpty()) emptyList() else open.distinctBy { it.raw }.filter { key(it) in keys }
}
