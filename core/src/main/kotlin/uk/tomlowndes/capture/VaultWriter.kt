package uk.tomlowndes.capture

import java.io.File
import java.time.LocalDate

/** An open task; [raw] is the exact line as it appears in the note at vault [path]. */
data class TaskItem(
    val raw: String, val text: String, val due: LocalDate?, val recurrence: String? = null,
    val path: String = VaultTasks.QUICK_TASK
)

/** A ticked task; [raw] is its `- [x]` line in the note at [path], [done] its ✅ date. */
data class TickedTask(val raw: String, val text: String, val done: LocalDate?, val path: String = VaultTasks.QUICK_TASK)

/** Open tasks plus ticked ones (Quick Task's first, newest first, then the rest of the vault). */
data class TaskLists(
    val open: List<TaskItem>, val done: List<TickedTask>, val quickAlert: QuickGuard.Alert? = null,
    /** Printed tasks whose `🆔` couldn't be saved on their line yet (printed-marks-v1); the app tries again next time. */
    val unmarked: List<TaskItem> = emptyList(),
)

/**
 * Result of ticking a task: the archived line and, for recurring tasks, the follow-up line left in Active.
 * In Quick Task, [at] is the line it was on and [steps] its subtasks as they were, so Undo can put both back.
 */
/**
 * A ticked task. [at] and [steps] are where it was and its sub-tasks as they were; [doneSteps] are those
 * sub-tasks as ticking the parent left them (ticked too), so Undo can find and reopen them.
 */
data class Completion(
    val doneLine: String,
    val nextLine: String?,
    val at: Int = -1,
    val steps: List<String> = emptyList(),
    val doneSteps: List<String> = emptyList(),
)

/** Where a removed task was ([at]) and, in Quick Task, its subtasks as they were, for Undo. */
data class Removed(val at: Int, val steps: List<String> = emptyList())

private val PRINT_LOCK = Any()
private val TICK_LOCK = Any()
/** When a printed task's line last refused its `🆔`, by note and line, so it isn't retried on every look. */
private val failedAt = mutableMapOf<String, Long>()
private const val RETRY_MS = 120_000L

/**
 * Tasks and quick notes in the vault. [cacheFile] keeps the vault-wide task scan between runs; [onTasksChanged]
 * runs after every task edit (Android refreshes its home screen widget there).
 */
class VaultWriter(
    private val vault: Vault, private val cacheFile: File? = null, private val onTasksChanged: () -> Unit = {},
    /** How long the vault's note list may be reused before walking every folder again (0: walk every time). */
    private val walkTtlMs: Long = 0,
    /** Where this device keeps its Quick Task copies (quick-task-guard-v1); null turns the guard off. */
    guardDir: File? = null,
    /** This device's list of printed tickets (printed-marks-v1, [PrintLog]); null keeps none. */
    private val printFile: File? = null,
    /** This device's recent ticks ([TickLog]), so un-tick can take a repeat's follow-up away; null keeps none. */
    private val tickFile: File? = null,
) {
    private val taskPath = "$INBOX/$TASK_FILE"
    private val guard = guardDir?.let { dir ->
        // Ticked tasks leave Quick Task, so the guard looks in the archive before calling one lost.
        QuickGuard.Store(dir, archived = { TaskArchive.done(vault).map { it.text }.toSet() })
    }

    private fun taskFile(create: Boolean): String? = when {
        vault.entry(taskPath) != null -> taskPath
        create -> {
            refuseIfMoved()
            vault.create(INBOX, TASK_FILE.removeSuffix(".md"), "md")
            // Same opt-out as the note Tom has: a new Quick Task without it can be moved by the Auto Note Mover plugin.
            VaultIo.write(vault, taskPath, QUICK_TASK_FRONTMATTER)
            taskPath
        }
        else -> null
    }

    /**
     * Quick Task missing from the inbox usually means something moved it (2026-11-11: it turned up in
     * 05 - Resources/Personal and a fresh, near-empty one was made in its place). Stop rather than start a second one.
     */
    private fun refuseIfMoved() {
        val moved = runCatching { vault.notes { p -> p.split("/").any { it.startsWith(".") } } }.getOrDefault(emptyList())
            .firstOrNull { it.path != taskPath && it.path.substringAfterLast('/') == TASK_FILE }
        if (moved != null) error("$TASK_FILE was moved to ${moved.path.substringBeforeLast('/')}. Move it back to $INBOX, then try again")
    }

    private val QUICK_TASK_FRONTMATTER = "---\nAutoNoteMover: disable\n---\n"

    private fun readLines(path: String): MutableList<String> = VaultIo.read(vault, path).split("\n").toMutableList()

    /** Edits a note (redone on the fresh copy if a sync lands meanwhile) and lets listeners know. */
    private fun edit(path: String, change: (MutableList<String>) -> Unit) {
        // Quick Task guard: look at the note before the app changes it, so an odd change from outside isn't
        // taken as good just because the app wrote after it.
        val g = guard?.takeIf { path == taskPath }
        val before = g?.let { runCatching { it.seen(VaultIo.read(vault, path)) }.getOrNull() }
        VaultIo.edit(vault, path, change = change)
        if (g != null) runCatching {
            val after = VaultIo.read(vault, path)
            if (before == null && g.pending() == null) g.save(after, true) else g.seen(after)
        }
        onTasksChanged()
    }

    /** Quick Task guard: what looks off right now, if anything. */
    fun quickAlert(): QuickGuard.Alert? = QuickGuard.withCopies(
        guard?.let { g -> runCatching { g.seen(taskFile(false)?.let { VaultIo.read(vault, it) }) }.getOrNull() }, strayCopies()
    )

    /** Other "⚡ Quick Task (n).md" notes in the inbox: the scan leaves them out, the banner points them out. */
    private fun strayCopies(): List<String> = runCatching {
        vault.list(INBOX).filter { !it.isDir }.map { "$INBOX/${it.name}" }.filter { QuickGuard.isCopy(it) }.sorted()
    }.getOrDefault(emptyList())

    /** Fix it: puts flattened steps back under their parents. */
    fun fixQuick() {
        val g = guard ?: return
        val good = g.lastGood()?.text() ?: return
        val file = taskFile(false) ?: error("Quick Task not found")
        VaultIo.edit(vault, file) { ls ->
            val fixed = QuickGuard.fix(ls, QuickGuard.check(good, ls.joinToString("\n")))
            ls.clear(); ls.addAll(fixed)
        }
        g.save(VaultIo.read(vault, file), true)
        onTasksChanged()
    }

    /** It's fine: the note as it is now becomes the good copy. */
    fun acceptQuick() {
        val file = taskFile(false) ?: return
        guard?.save(VaultIo.read(vault, file), true)
    }

    /** This device's Quick Task copies, newest first. */
    fun quickCopies(): List<QuickGuard.Copy> = guard?.copies().orEmpty()

    /** Puts [c] back as Quick Task. The note as it is now is kept as a copy first. */
    fun restoreQuick(c: QuickGuard.Copy) {
        val g = guard ?: return
        val text = c.text()
        val file = taskFile(true) ?: error("Cannot create task note")
        val current = VaultIo.read(vault, file)
        if (current.isNotBlank()) g.save(current, false)
        VaultIo.edit(vault, file) { ls -> ls.clear(); ls.addAll(text.removeSuffix("\n").split("\n")) }
        g.save(VaultIo.read(vault, file), true)
        onTasksChanged()
    }

    fun addTask(text: String, due: String?) {
        val file = taskFile(true) ?: error("Cannot create task note")
        edit(file) { TaskNote.insertActive(it, TaskNote.newTask(text, due)) }
    }

    /** Open tasks in Quick Task's "## Active" section, in note order. */
    fun listQuickTasks(): List<TaskItem> {
        val file = taskFile(false) ?: return emptyList()
        return TaskNote.list(readLines(file))
    }

    /** Quick Task's open tasks first, then `#task` tasks from every other note in the vault. */
    fun listTasks(): List<TaskItem> {
        val open = listQuickTasks() + VaultScan.tasks(vault, cacheFile, walkTtlMs)
        return if (healPrinted(open).first > 0) listQuickTasks() + VaultScan.tasks(vault, cacheFile, walkTtlMs) else open
    }

    /** [listTasks] plus ticked tasks, from the same vault scan. */
    fun listTaskLists(): TaskLists {
        val first = readTaskLists()
        if (printFile == null) return first
        val log = printed()
        val kept = PrintLog.prune(log, first.done, java.time.LocalDateTime.now())
        if (kept.size != log.size) synchronized(PRINT_LOCK) { savePrinted(kept) }
        val (fixed, still) = healPrinted(first.open)
        return (if (fixed > 0) readTaskLists() else first).copy(unmarked = still)
    }

    // ---- printed tickets (printed-marks-v1) ----

    /** This device's printed tickets, newest last. */
    fun printed(): List<Printed> = printFile?.let { f -> runCatching { PrintLog.decode(f.takeIf { it.exists() }?.readText()) }.getOrNull() } ?: emptyList()

    private fun savePrinted(log: List<Printed>) {
        val f = printFile ?: return
        runCatching { f.parentFile?.mkdirs(); f.writeText(PrintLog.encode(log)) }
    }

    /** Notes that [items] were printed just now, before their ids go on their lines. */
    fun recordPrinted(items: List<Printed>) {
        if (printFile == null || items.isEmpty()) return
        synchronized(PRINT_LOCK) { savePrinted(PrintLog.add(printed(), items)) }
    }

    /** The id this device printed [t] with, when its line lost it. */
    fun printedId(t: TaskItem, open: List<TaskItem>): String? =
        PrintLog.missing(printed(), open).firstOrNull { (m, _) -> m.path == t.path && m.raw == t.raw }?.second

    /**
     * Puts a lost `🆔` back on each printed task that's missing it. A line that won't take it is left for a couple of
     * minutes before trying again. Returns how many were fixed and the tasks still without their id.
     */
    private fun healPrinted(open: List<TaskItem>): Pair<Int, List<TaskItem>> {
        if (printFile == null) return 0 to emptyList()
        val missing = PrintLog.missing(printed(), open)
        if (missing.isEmpty()) return 0 to emptyList()
        val now = System.currentTimeMillis()
        var fixed = 0
        val still = mutableListOf<TaskItem>()
        for ((t, id) in missing) {
            val key = t.path + "\u0000" + t.raw
            val last = synchronized(PRINT_LOCK) { failedAt[key] }
            if (last != null && now - last < RETRY_MS) { still += t; continue }
            if (runCatching { giveTicketId(t, id) }.isSuccess) fixed++
            else { still += t; synchronized(PRINT_LOCK) { failedAt[key] = now } }
        }
        return fixed to still
    }

    private fun readTaskLists(): TaskLists {
        val text = taskFile(false)?.let { VaultIo.read(vault, it) }
        val quick = text?.split("\n")
        val alert = QuickGuard.withCopies(guard?.let { g -> runCatching { g.seen(text) }.getOrNull() }, strayCopies())
        val (open, done) = VaultScan.scan(vault, cacheFile, walkTtlMs)
        return TaskLists(
            (quick?.let { TaskNote.list(it) } ?: emptyList()) + open,
            TaskArchive.done(vault) + (quick?.let { TaskNote.listDone(it) } ?: emptyList()) + done,
            alert,
        )
    }

    /** This device's recent ticks, newest last. */
    fun ticks(): List<TickLog.Tick> = tickFile?.let { f -> runCatching { TickLog.decode(f.takeIf { it.exists() }?.readText()) }.getOrNull() } ?: emptyList()

    private fun saveTicks(change: (List<TickLog.Tick>) -> List<TickLog.Tick>) {
        val f = tickFile ?: return
        synchronized(TICK_LOCK) { runCatching { f.parentFile?.mkdirs(); f.writeText(TickLog.encode(change(ticks()))) } }
    }

    /** Starts this device's tick log from [log] (ticks kept elsewhere before), if it has none yet. */
    fun seedTicks(log: List<TickLog.Tick>) {
        val f = tickFile ?: return
        if (log.isNotEmpty() && !f.exists()) saveTicks { log.takeLast(TickLog.KEEP) }
    }

    /**
     * Un-ticks [d]; [nextLine] is the follow-up a repeat left when it was ticked, removed again if still there.
     * With no [nextLine], the tick log is asked for it.
     */
    fun untickTask(d: TickedTask, nextLine: String? = TickLog.nextFor(ticks(), d.raw)) {
        untickAt(d, nextLine)
        saveTicks { TickLog.remove(it, d.raw) }
    }

    private fun untickAt(d: TickedTask, nextLine: String?) {
        if (d.path == VaultTasks.QUICK_TASK) {
            val file = taskFile(false) ?: error("Task note not found")
            TaskArchive.untick(vault, d.raw, nextLine) { edit(file, it) }
        } else {
            val path = d.path.takeIf { vault.entry(it)?.isDir == false } ?: error("Note moved in Obsidian, refreshed")
            edit(path) { VaultTasks.untickInPlace(it, d.raw, nextLine) }
        }
    }

    private fun isQuick(t: TaskItem) = t.path == VaultTasks.QUICK_TASK

    /** The note [t] lives in. */
    private fun noteOf(t: TaskItem): String {
        if (isQuick(t)) return taskFile(false) ?: error("Task note not found")
        return t.path.takeIf { vault.entry(it)?.isDir == false } ?: error("Note moved in Obsidian, refreshed")
    }

    /**
     * Ticks the task. In Quick Task it moves to its month's note ([TaskArchive]); in any other note it is ticked where it is.
     * Its open sub-tasks are ticked with it (they go along to the archive from Quick Task); Undo reopens them.
     * With [recurring], a task that has a 🔁 rule also leaves its next occurrence in place, like the Tasks plugin does.
     */
    fun completeTask(t: TaskItem, recurring: Boolean = true): Completion {
        val c = TaskNote.completion(t.raw, LocalDate.now(), recurring)
        val note = noteOf(t)
        var out = c
        if (isQuick(t)) out = TaskArchive.complete(vault, t.raw, c) { edit(note, it) }
        else edit(note) { out = VaultTasks.completeInPlace(it, t.raw, c) }
        saveTicks { TickLog.add(it, TickLog.Tick(out.doneLine, System.currentTimeMillis(), out.nextLine)) }
        return out
    }

    /**
     * Rewrites this task's wording, due date, recurrence and estimate on its current line.
     * Anything else on the line (priority, scheduled date, fields the app doesn't edit) stays.
     * If that exact line is no longer in the note, throws and writes nothing.
     * Returns the line as it now stands.
     */
    fun editTask(t: TaskItem, text: String, due: LocalDate?, recurrence: String?, minutes: Int?, priority: Priority? = null): String {
        val edited = TaskRules.editedLine(t.raw, text, due, recurrence, minutes)
        // Priority (priority-flags-v1): null leaves the line's mark alone.
        val updated = if (priority == null || priority == Priority.of(edited)) edited else Priority.with(edited, priority)
        edit(noteOf(t)) { TaskNote.replace(it, t.raw, updated) }
        return updated
    }

    /** Changes (or clears, for null) a task's due date in place. Returns the task's new line. */
    fun rescheduleTask(t: TaskItem, date: LocalDate?): String {
        val updated = TaskRules.withDue(t.raw, date)
        edit(noteOf(t)) { TaskNote.replace(it, t.raw, updated) }
        return updated
    }

    /** Marks the task cancelled (`- [-] … ❌ date`) where it is; the line is kept. */
    fun cancelTask(t: TaskItem, today: LocalDate = LocalDate.now()) {
        edit(noteOf(t)) { TaskNote.replace(it, t.raw, WeeklyReview.cancelled(t.raw, today)) }
    }

    /** Gives the task a time today (Visual day), or clears it for null. Returns the new line. */
    fun setTime(t: TaskItem, start: java.time.LocalTime?, minutes: Int): String {
        val updated = DayPlan.withTime(t.raw, start, minutes)
        edit(noteOf(t)) { TaskNote.replace(it, t.raw, updated) }
        return updated
    }

    /** Drag to a free gap (windows-catchup-v1): due [date] and a [start] time for its estimate. Returns the new line. */
    fun planAt(t: TaskItem, date: LocalDate, start: java.time.LocalTime): String {
        val updated = DayPlan.withTime(TaskRules.withDue(t.raw, date), start, DayPlan.minutes(t))
        edit(noteOf(t)) { TaskNote.replace(it, t.raw, updated) }
        return updated
    }

    /** Break it down: adds [steps] as indented subtasks under the task. */
    fun addSubtasks(t: TaskItem, steps: List<Step>) {
        if (steps.isEmpty()) return
        edit(noteOf(t)) { Breakdown.insert(it, t.raw, steps) }
    }

    /** Edit task sub-list: moves the sub-task [step] before or [after] its sibling [target], under [parent]. */
    fun moveSubtask(parent: TaskItem, step: TaskItem, target: TaskItem, after: Boolean) {
        edit(noteOf(parent)) { Breakdown.move(it, step.raw, target.raw, after) }
    }

    /** Sets (or clears) the task's `⏱` estimate in place. Returns the new line. */
    fun setEstimate(t: TaskItem, minutes: Int?): String {
        val updated = TaskRules.withMinutes(t.raw, minutes)
        edit(noteOf(t)) { TaskNote.replace(it, t.raw, updated) }
        return updated
    }

    /** Ticket Rail: puts `🆔 [id]` on the task's line once its ticket has printed. Returns the new line. */
    fun giveTicketId(t: TaskItem, id: String): String {
        val updated = TicketRail.withId(t.raw, id)
        if (updated != t.raw) edit(noteOf(t)) { TaskNote.replace(it, t.raw, updated) }
        return updated
    }

    /** Removes the task. Returns where it was, for [restoreTask]. In Quick Task its subtasks stay, moved up a level. */
    fun deleteTask(t: TaskItem): Removed {
        var out = Removed(-1)
        edit(noteOf(t)) { out = if (isQuick(t)) TaskNote.delete(it, t.raw) else Removed(VaultTasks.delete(it, t.raw)) }
        return out
    }

    /** Undo for [completeTask] (pass its [Completion]), [deleteTask] (its line [at]) or a reschedule ([replace]). */
    fun restoreTask(t: TaskItem, done: Completion?, replace: String? = null, at: Removed? = null) {
        if (isQuick(t)) {
            val file = taskFile(true) ?: return
            var here = false
            edit(file) { here = done != null && done.doneLine in it; TaskNote.restore(it, t.raw, done, replace, at) }
            if (done != null && !here) TaskArchive.forget(vault, done)
        } else {
            edit(noteOf(t)) { VaultTasks.restoreInPlace(it, t.raw, done, replace, at?.at) }
        }
        if (done != null) saveTicks { TickLog.remove(it, done.doneLine) }
    }

    /** Every note in the vault except dot-folders, for quick search. */
    fun allNotes(): List<VaultNote> = vault.notes { p -> p.split("/").any { it.startsWith(".") } }

    /** Adds a `#task` line (with optional [due]) under the note's "## Tasks", or [text] as a plain line at its end. */
    fun addToNote(note: VaultNote, text: String, asTask: Boolean, due: LocalDate?) {
        val line = if (asTask) TaskNote.newTask(text.replace(Regex("\\s*\\n\\s*"), " "), due?.toString()) else text.trim()
        edit(note.path) { if (asTask) NoteSearch.addTask(it, line) else NoteSearch.addLine(it, line) }
    }

    /** Writes a note named [name] (a free name is picked if it's taken) into the Read It Later inbox. */
    fun addNote(name: String, content: String) {
        VaultIo.write(vault, vault.create("$INBOX/$RIL_DIR", name, "md"), content)
    }

    /** Writes a note named [name] (a free name is picked if it's taken) into the inbox. */
    fun addInboxNote(name: String, content: String) {
        VaultIo.write(vault, vault.create(INBOX, name, "md"), content)
    }

    /** True when an inbox note named [name] (or "[name] (1)") already holds exactly [content]. */
    fun hasInboxNote(name: String, content: String): Boolean =
        inboxNamed(name).any { VaultIo.read(vault, "$INBOX/${it.name}") == content }

    /**
     * Writes [content] into the inbox under [name]. If that exact note is already there, or an empty
     * file was left by a failed write of it, that file is reused so a retry doesn't add a second copy.
     * Returns the note's path.
     */
    fun putInboxNote(name: String, content: String): String {
        val named = inboxNamed(name)
        named.firstOrNull { VaultIo.read(vault, "$INBOX/${it.name}") == content }?.let { return "$INBOX/${it.name}" }
        val hole = named.firstOrNull { VaultIo.read(vault, "$INBOX/${it.name}").isEmpty() }
        if (hole != null) {
            val path = "$INBOX/${hole.name}"
            VaultIo.write(vault, path, content)
            return path
        }
        val path = vault.create(INBOX, name, "md")
        try {
            VaultIo.write(vault, path, content)
        } catch (e: Exception) {
            runCatching { vault.delete(path) }
            throw e
        }
        return path
    }

    /** Adds [lines] at the end of the inbox's running note (`01 - Inbox/Inbox.md`), making it if needed. Rapid-log notes and events go here. */
    fun appendInbox(lines: List<String>) {
        if (lines.isEmpty()) return
        val path = "$INBOX/$INBOX_NOTE"
        if (vault.entry(path) == null) VaultIo.write(vault, vault.create(INBOX, INBOX_NOTE.removeSuffix(".md"), "md"), "")
        VaultIo.edit(vault, path) { ls ->
            while (ls.isNotEmpty() && ls.last().isBlank()) ls.removeAt(ls.size - 1)
            ls.addAll(lines)
            ls.add("")
        }
    }

    /** Removes the note at [path]. Used to undo a capture note when the rest of the save fails. */
    fun deleteNote(path: String) { vault.delete(path); VaultScan.touched(path) }

    /**
     * Adds a dated line for [text] to the note at [path], under [heading] (null: the end). The note is read again
     * just before the write, so a sync that landed meanwhile isn't written over. Returns the lines added, or null
     * when they were already there. Throws when the note has moved or been deleted.
     */
    fun appendToNote(path: String, heading: String?, text: String, today: java.time.LocalDate = java.time.LocalDate.now()): List<String>? {
        if (vault.entry(path)?.isDir != false) error("Note moved in Obsidian, pick it again")
        var added: List<String>? = null
        VaultIo.edit(vault, path) { lines -> added = NoteAppend.insert(lines, heading, text, today) }
        VaultScan.touched(path)
        return added
    }

    /** Undo for [appendToNote]: takes the added lines out again if they are still there. */
    fun removeFromNote(path: String, added: List<String>) {
        if (vault.entry(path)?.isDir != false) return
        VaultIo.edit(vault, path) { lines -> NoteAppend.remove(lines, added) }
        VaultScan.touched(path)
    }

    private fun inboxNamed(name: String): List<Vault.Entry> {
        val re = Regex("^${Regex.escape(name)}( \\(\\d+\\))?\\.md$")
        return vault.list(INBOX).filter { !it.isDir && re.matches(it.name) }
    }

    companion object {
        const val INBOX = "01 - Inbox"
        const val RIL_DIR = "ReadItLater Inbox"
        const val TASK_FILE = "⚡ Quick Task.md"
        const val INBOX_NOTE = "Inbox.md"
    }
}
