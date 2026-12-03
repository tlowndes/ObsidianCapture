package uk.tomlowndes.capture

/**
 * Tasks kept in any note of the vault, not just Quick Task, as plain functions on a note's lines so they can be
 * tested without a phone. A task is an open `- [ ]` line tagged `#task`, like the Tasks plugin's global filter.
 * Done tasks are ticked where they are; only Quick Task moves them to its Archive.
 */
object VaultTasks {
    const val QUICK_TASK = "${VaultWriter.INBOX}/${VaultWriter.TASK_FILE}"

    /** Folders never scanned for tasks (besides dot-folders and the vault's templates folder). */
    val SKIP = listOf("99 - Meta", "${VaultWriter.INBOX}/${VaultWriter.RIL_DIR}")

    /** Open `#task` lines in [lines], skipping frontmatter and code blocks (where `tasks` queries live). */
    fun parseNote(lines: List<String>, path: String): List<TaskItem> {
        val out = mutableListOf<TaskItem>()
        var fence = false
        var i = 0
        if (lines.firstOrNull()?.trim() == "---") {
            val end = (1 until lines.size).firstOrNull { lines[it].trim() == "---" }
            if (end != null) i = end + 1
        }
        while (i < lines.size) {
            val line = lines[i++]
            if (line.trimStart().startsWith("```") || line.trimStart().startsWith("~~~")) { fence = !fence; continue }
            if (fence || !TAG.containsMatchIn(line)) continue
            TaskNote.parse(line)?.let { out.add(it.copy(path = path)) }
        }
        return out
    }

    /** Every `#task` line in [lines], open or ticked, outside frontmatter and code blocks. */
    fun taskLines(lines: List<String>): List<String> {
        val out = mutableListOf<String>()
        var fence = false
        var i = 0
        if (lines.firstOrNull()?.trim() == "---") {
            val end = (1 until lines.size).firstOrNull { lines[it].trim() == "---" }
            if (end != null) i = end + 1
        }
        while (i < lines.size) {
            val line = lines[i++]
            if (line.trimStart().startsWith("```") || line.trimStart().startsWith("~~~")) { fence = !fence; continue }
            if (fence || !TAG.containsMatchIn(line)) continue
            if (TaskNote.parse(line) != null || TaskNote.parseDone(line) != null) out.add(line)
        }
        return out
    }

    /** Un-ticks [doneLine] where it is, and drops [nextLine] (a repeat's follow-up) if it's still there. */
    fun untickInPlace(lines: MutableList<String>, doneLine: String, nextLine: String?) {
        val i = lines.indexOf(doneLine)
        if (i < 0) error("Task changed in Obsidian, refreshed")
        lines[i] = TaskNote.reopened(doneLine)
        nextLine?.let { n -> lines.indexOf(n).takeIf { it >= 0 }?.let { lines.removeAt(it) } }
    }

    /** Whether [path] (a vault-relative folder or note path) is left out of the scan. */
    fun skipped(path: String, templates: List<String>): Boolean {
        if (path.split("/").any { it.startsWith(".") }) return true
        if (QuickGuard.isCopy(path)) return true // a stray Quick Task copy would list every task twice
        return (SKIP + templates).filter { it.isNotBlank() }.any { path == it || path.startsWith("$it/") }
    }

    /**
     * Ticks [raw] where it is; a recurring task's next occurrence goes just above it, as the Tasks plugin does.
     * A one-off task's open sub-tasks are ticked with it. Returns [c] with those sub-tasks, for [restoreInPlace].
     */
    fun completeInPlace(lines: MutableList<String>, raw: String, c: Completion): Completion {
        val i = lines.indexOf(raw)
        if (i < 0) error("Task changed in Obsidian, refreshed")
        val steps = if (c.nextLine == null) TaskNote.stepsUnder(lines, i) else emptyList()
        val doneSteps = steps.map { TaskNote.tickStep(it, c.doneLine) }
        lines[i] = c.doneLine
        doneSteps.forEachIndexed { k, s -> lines[i + 1 + k] = s }
        if (c.nextLine != null) lines.add(i, c.nextLine)
        return c.copy(at = i, steps = steps, doneSteps = doneSteps)
    }

    /** Removes [raw] and returns the line it was on, for [restoreInPlace]. */
    fun delete(lines: MutableList<String>, raw: String): Int {
        val i = lines.indexOf(raw)
        if (i < 0) error("Task changed in Obsidian, refreshed")
        lines.removeAt(i)
        return i
    }

    /** Undo for [completeInPlace] (pass its [Completion]), [delete] (its line [at]) or a reschedule ([replace]). */
    fun restoreInPlace(lines: MutableList<String>, raw: String, done: Completion?, replace: String? = null, at: Int? = null) {
        if (done != null) {
            val i = lines.indexOf(done.doneLine)
            if (i < 0) error("Task changed in Obsidian")
            lines[i] = raw
            done.doneSteps.forEachIndexed { k, s -> if (i + 1 + k < lines.size && lines[i + 1 + k] == s) lines[i + 1 + k] = done.steps[k] }
            done.nextLine?.let { next -> lines.indexOf(next).takeIf { it >= 0 }?.let { lines.removeAt(it) } }
            return
        }
        if (replace != null) {
            val i = lines.indexOf(replace)
            if (i < 0) error("Task changed in Obsidian")
            lines[i] = raw
            return
        }
        lines.add((at ?: lines.size).coerceIn(0, lines.size), raw)
    }

    /** "Projects/House move.md" -> "House move". */
    fun noteName(path: String) = path.substringAfterLast("/").removeSuffix(".md")

    private val TAG = Regex("(^|\\s)#task(/|\\s|$)")
}
