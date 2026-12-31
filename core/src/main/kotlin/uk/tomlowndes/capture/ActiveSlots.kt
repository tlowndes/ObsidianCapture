package uk.tomlowndes.capture

/**
 * One In, One Out: five active project slots. Ideas, paused and done projects never count, and nor do work projects.
 * A busy spell drops the limit to three. Nothing here changes a project on its own; the screen asks first.
 */
object ActiveSlots {
    const val LIMIT = 5
    const val BUSY_LIMIT = 3

    /** One project's status change, with the status it had, so it can be put back if a save fails. */
    data class Change(val title: String, val from: String, val to: String)

    enum class Action(val status: String) { FINISH("done"), PAUSE("paused"), BIN("done") }

    fun limit(busySpell: Boolean) = if (busySpell) BUSY_LIMIT else LIMIT

    /** The projects that take a slot: active and not work. */
    fun counted(all: List<IdeaSummary>): List<IdeaSummary> =
        all.filter { it.status.equals("active", ignoreCase = true) && !it.area.equals("work", ignoreCase = true) }

    /** True when making one more project active would go past the limit, so one has to make room first. */
    fun needsRoom(all: List<IdeaSummary>, busySpell: Boolean = false): Boolean = counted(all).size >= limit(busySpell)

    /** How many slots are free, never below zero. */
    fun free(all: List<IdeaSummary>, busySpell: Boolean = false): Int = (limit(busySpell) - counted(all).size).coerceAtLeast(0)

    /** How many of the five are taken: "Active 4 of 5", or "14 active, 5 slots" while there are too many. */
    fun words(n: Int): String = if (n > LIMIT) "$n active, $LIMIT slots" else "Active $n of $LIMIT"

    /** The sheet's list: every counted project, the one left longest untouched first. */
    fun oldestFirst(all: List<IdeaSummary>): List<IdeaSummary> = counted(all).sortedBy { it.modified }

    /**
     * The changes for "[incoming] goes active and [picked] makes room": the picked one gets [action], the incoming
     * one goes active. Null if [picked] isn't one of the counted projects.
     * The paused one is listed first, so it is written first.
     */
    fun plan(all: List<IdeaSummary>, picked: String, action: Action, incoming: IdeaSummary?): List<Change>? {
        val p = counted(all).firstOrNull { it.title == picked } ?: return null
        val makeRoom = Change(p.title, p.status, action.status)
        // With no incoming project (the "pick your five" card) only the picked one changes.
        return if (incoming == null) listOf(makeRoom) else listOf(makeRoom, Change(incoming.title, incoming.status, "active"))
    }

    /**
     * "Pick your five": [keep] are the projects ticked to stay active (at most [limit]). Every other counted project
     * is paused together. Null if too many are ticked or one isn't counted.
     */
    fun pauseRest(all: List<IdeaSummary>, keep: Set<String>, busySpell: Boolean = false): List<Change>? {
        val counted = counted(all)
        if (keep.size > limit(busySpell) || keep.any { k -> counted.none { it.title == k } }) return null
        return counted.filter { it.title !in keep }.map { Change(it.title, it.status, "paused") }
    }

    /** The reverse of [changes], for Undo: each project back to the status it had. */
    fun undo(changes: List<Change>): List<Change> = changes.map { Change(it.title, it.to, it.from) }

    /**
     * Writes [changes] in order. If one write fails, the ones already written are put back, newest first, and the
     * result is false. Nothing is left half done.
     */
    fun apply(changes: List<Change>, write: (title: String, status: String) -> Unit): Boolean {
        val done = mutableListOf<Change>()
        for (c in changes) {
            try {
                write(c.title, c.to)
                done += c
            } catch (e: Exception) {
                for (d in done.asReversed()) runCatching { write(d.title, d.from) }
                return false
            }
        }
        return true
    }
}
