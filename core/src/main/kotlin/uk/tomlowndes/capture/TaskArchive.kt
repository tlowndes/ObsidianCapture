package uk.tomlowndes.capture

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/**
 * Ticked Quick Task tasks, kept out of Quick Task in one note per month ("99 - Meta/Task archive/2026-12.md"), so
 * the note both devices keep rewriting holds little more than open tasks.
 *
 * Moving a task touches two notes. The copy is always written before the original is removed, so a save that fails
 * half way leaves the task twice, never nowhere. Ticks from before this (and from devices on an older version) are
 * still under Quick Task's "## Archive"; those are read and un-ticked there.
 */
object TaskArchive {
    const val DIR = "${FlightNotes.DIR}/Task archive"
    private const val CHANGED = "Task changed in Obsidian, refreshed"

    private class Cached(val modified: Long, val size: Long, val lines: List<String>)
    private val cache = HashMap<String, Cached>()

    fun pathFor(day: LocalDate) = "$DIR/${YearMonth.from(day)}.md"

    /** A new month's note. It opts out of the Auto Note Mover plugin, which moves notes by the tags on their tasks. */
    private fun header(day: LocalDate) = listOf(
        "---", "type: task-archive", "month: ${YearMonth.from(day)}", "AutoNoteMover: disable", "---",
        "# Done tasks · ${day.month.getDisplayName(TextStyle.FULL, Locale.UK)} ${day.year}", "", "",
    )

    /** Every archive note's path and lines, newest month first. Only notes that changed are read again. */
    private fun notes(v: Vault): List<Pair<String, List<String>>> {
        val files = v.list(DIR).filter { !it.isDir && it.name.endsWith(".md") && !it.name.startsWith(".") }.sortedByDescending { it.name }
        if (files.isEmpty()) return emptyList()
        val root = v.javaClass.name + "|" + runCatching { v.handle(DIR).toString() }.getOrDefault("") + "|"
        return files.map { e ->
            val path = "$DIR/${e.name}"
            val hit = synchronized(cache) { cache[root + path] }?.takeIf { e.modified != 0L && it.modified == e.modified && it.size == e.size }
            path to (hit ?: Cached(e.modified, e.size, VaultIo.read(v, path).split("\n")).also { synchronized(cache) { cache[root + path] = it } }).lines
        }
    }

    /** Edits an archive note and forgets its cached copy (a quick second save can keep the same time and size). */
    private fun edit(v: Vault, path: String, change: (MutableList<String>) -> Unit) = try {
        VaultIo.edit(v, path, change = change)
    } finally {
        synchronized(cache) { cache.keys.removeAll { it.endsWith("|$path") } }
    }

    /** Archived ticks, newest first. They count as Quick Task's, which is where un-ticking puts them back. */
    fun done(v: Vault): List<TickedTask> = notes(v).flatMap { (_, ls) -> ls.mapNotNull { TaskNote.parseDone(it) } }

    /**
     * Ticks [raw] in Quick Task: the ticked line (and its sub-tasks) goes to the top of its month's note, then leaves
     * Quick Task through [editQuick]. Throws, with nothing written, if the line is no longer there.
     */
    fun complete(v: Vault, raw: String, c: Completion, editQuick: ((MutableList<String>) -> Unit) -> Unit): Completion = VaultIo.locked {
        val plan = TaskNote.take(quickLines(v), raw, c)
        val block = listOf(plan.doneLine) + plan.doneSteps
        val path = add(v, TaskNote.parseDone(c.doneLine)?.done ?: LocalDate.now(), block)
        var out = plan
        try {
            editQuick { ls ->
                out = TaskNote.take(ls, raw, c)
                if (out.doneSteps != plan.doneSteps) error(CHANGED)
            }
        } catch (e: Exception) {
            // Take the copy back only when the task is certainly still open; if in doubt, twice beats lost.
            if (runCatching { raw in quickLines(v) }.getOrDefault(false)) runCatching { remove(v, path, block) }
            throw e
        }
        out
    }

    /** Un-ticks [doneLine], from the archive or from Quick Task's own "## Archive". */
    fun untick(v: Vault, doneLine: String, nextLine: String?, editQuick: ((MutableList<String>) -> Unit) -> Unit) = VaultIo.locked {
        if (doneLine in quickLines(v)) {
            editQuick { TaskNote.untick(it, doneLine, nextLine) }
        } else {
            val (path, ls) = notes(v).firstOrNull { doneLine in it.second } ?: error(CHANGED)
            val steps = TaskNote.stepsUnder(ls, ls.indexOf(doneLine))
            editQuick { TaskNote.putBack(it, doneLine, steps, nextLine) }
            remove(v, path, listOf(doneLine) + steps)
        }
    }

    /** Undo: the task is open again in Quick Task, so its archived copy goes. */
    fun forget(v: Vault, c: Completion) = VaultIo.locked {
        val path = notes(v).firstOrNull { c.doneLine in it.second }?.first
        if (path != null) remove(v, path, listOf(c.doneLine) + c.doneSteps)
    }

    private fun quickLines(v: Vault) = VaultIo.readForEdit(v, VaultTasks.QUICK_TASK).split("\n").toMutableList()

    private fun add(v: Vault, day: LocalDate, block: List<String>): String {
        val path = pathFor(day).let { p ->
            if (v.entry(p) != null) p else { v.mkdirs(DIR); v.create(DIR, YearMonth.from(day).toString(), "md") }
        }
        edit(v, path) { ls ->
            if (ls.all { it.isBlank() }) { ls.clear(); ls.addAll(header(day)) }
            val title = ls.indexOfFirst { it.startsWith("# ") }
            var at = if (title >= 0) title + 1 else ls.size
            if (at < ls.size && ls[at].isBlank()) at++
            ls.addAll(at, block)
        }
        return path
    }

    /** Takes out [block]'s first line and the sub-tasks still under it. */
    private fun remove(v: Vault, path: String, block: List<String>) = edit(v, path) { ls ->
        val i = ls.indexOf(block.first())
        if (i >= 0) {
            ls.removeAt(i)
            for (s in block.drop(1)) if (i < ls.size && ls[i] == s) ls.removeAt(i)
        }
    }
}
