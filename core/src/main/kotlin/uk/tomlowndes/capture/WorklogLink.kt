package uk.tomlowndes.capture

/**
 * A Flight Deck task linked to a Worklog task. The link lives at the end of the task's line in the vault as
 * `⏱wl:<id>`, so it survives ticking, repeats and the archive, which all keep the line's text.
 */
object WorklogLink {
    private val MARK = Regex("""\s*⏱wl:(\d+)""")

    /** The Worklog task id on this line, or null if it isn't linked. */
    fun idOf(raw: String): Long? = MARK.find(raw)?.groupValues?.get(1)?.toLongOrNull()

    /** The text without the link marker, for showing and editing. */
    fun strip(text: String): String = text.replace(MARK, "").trimEnd()

    /** The text with the link set to [id], or removed when [id] is null. */
    fun with(text: String, id: Long?): String {
        val base = strip(text)
        return if (id == null) base else "$base ⏱wl:$id"
    }
}
