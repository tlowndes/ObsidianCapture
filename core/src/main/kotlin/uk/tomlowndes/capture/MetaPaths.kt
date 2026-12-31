package uk.tomlowndes.capture

/**
 * Flight Deck data notes live in [HOME] (`99 - Meta/Flight Deck/`). Until the vault tidy moves them they may
 * still sit directly under [META]. Every vault read, write, list and create goes through [forRead] / [forWrite]
 * so both layouts keep working.
 *
 * Read: the new path if it exists, otherwise the old `99 - Meta/<name>` path.
 * Write: the new path if it exists, otherwise the old path if that exists, otherwise the new path.
 * A file inside a relocatable folder follows the folder: if the old folder is still the one on disk, new files
 * in that folder stay there so the set is not split.
 *
 * Notes written by the Oracle box ([BOX_FILES], [BOX_FOLDERS]) are read from whichever place holds them, preferring
 * the new one. A new box note is made in the old `99 - Meta/` place, where the box looks. Assets, Templates,
 * Scripts, Archive and Sort trash stay too; they are vault furniture, not Flight Deck data.
 */
object MetaPaths {
    const val META = "99 - Meta"
    const val HOME = "$META/Flight Deck"

    /** Single notes that used to sit directly under [META]. */
    val FILES = listOf(
        "Chores.md",
        "Cool-off.md",
        "Did I checks.md",
        "Email settings.md",
        "Email state.md",
        "Events.md",
        "Focus log.md",
        "Habits.md",
        "Journal prompts.md",
        "Launch Pad kit.md",
        "Places.md",
        "Refill.md",
        "Routines.md",
        "Stuck menu.md",
        "Receipt quests.md",
        "Receipt quest log.md",
        "capture-config.json",
        "Briefing.md",
        "Where I was.md",
        "Highlights.md",
        "Shopping list.md",
    )

    /** Folders of Flight Deck data that used to sit directly under [META]. */
    val FOLDERS = listOf(
        "Kits",
        "Did I",
        "Claude spend",
        "Day receipts",
        "Task archive",
        "Spend",
        "Scans",
    )

    /** Notes the Oracle box writes. The app only reads them, and it makes a missing one in the old place. */
    val BOX_FILES = listOf("Daily Brief.md", "Email.md", "Shared list.md")

    /** Folders the Oracle box writes into (check-now, calendar-out, inbox.json). */
    val BOX_FOLDERS = listOf("Inbox")

    fun home(name: String) = "$HOME/$name"
    fun legacy(name: String) = "$META/$name"

    /**
     * Box-owned [path] mapped to a real place: the new copy if it exists, else the old one. Neither exists: the old
     * place, which is where the box writes. Null when [path] is not a box note.
     */
    private fun boxRoute(path: String, exists: (String) -> Boolean): String? {
        fun pick(neu: String, old: String) = when {
            exists(neu) -> neu
            exists(old) -> old
            else -> old
        }
        for (name in BOX_FILES) {
            val neu = home(name)
            val old = legacy(name)
            if (path == neu || path == old) return pick(neu, old)
        }
        for (name in BOX_FOLDERS) {
            val neu = home(name)
            val old = legacy(name)
            if (path == neu || path == old) return pick(neu, old)
            if (path.startsWith("$neu/")) return pick(neu, old) + path.removePrefix(neu)
            if (path.startsWith("$old/")) return pick(neu, old) + path.removePrefix(old)
        }
        return null
    }

    /** New path and old path for [path], or null when [path] is not a relocatable Flight Deck note. */
    fun aliases(path: String): Pair<String, String>? {
        for (name in FILES) {
            val neu = home(name)
            val old = legacy(name)
            if (path == neu || path == old) return neu to old
        }
        for (name in FOLDERS) {
            val neu = home(name)
            val old = legacy(name)
            if (path == neu || path == old) return neu to old
            if (path.startsWith("$neu/")) return path to (old + path.removePrefix(neu))
            if (path.startsWith("$old/")) return (neu + path.removePrefix(old)) to path
        }
        return null
    }

    fun folderAliases(path: String): Pair<String, String>? {
        for (name in FOLDERS) {
            val neu = home(name)
            val old = legacy(name)
            if (path == neu || path == old) return neu to old
            if (path.startsWith("$neu/") || path.startsWith("$old/")) return neu to old
        }
        return null
    }

    /** Where to read [path]. [exists] is the raw vault check, with no remapping. */
    fun forRead(path: String, exists: (String) -> Boolean): String {
        boxRoute(path, exists)?.let { return it }
        val (neu, old) = aliases(path) ?: return path
        return when {
            exists(neu) -> neu
            exists(old) -> old
            else -> neu
        }
    }

    /** Where to write [path]. [exists] is the raw vault check, with no remapping. */
    fun forWrite(path: String, exists: (String) -> Boolean): String {
        boxRoute(path, exists)?.let { return it }
        folderAliases(path)?.let { (folderNew, folderOld) ->
            val folder = when {
                exists(folderNew) -> folderNew
                exists(folderOld) -> folderOld
                else -> folderNew
            }
            val rest = when {
                path == folderNew || path == folderOld -> ""
                path.startsWith("$folderNew/") -> path.removePrefix(folderNew)
                path.startsWith("$folderOld/") -> path.removePrefix(folderOld)
                else -> ""
            }
            return folder + rest
        }
        val (neu, old) = aliases(path) ?: return path
        return when {
            exists(neu) -> neu
            exists(old) -> old
            else -> neu
        }
    }

    /** Leftover private notes, at either the old place or the new one. */
    fun isPrivate(path: String): Boolean {
        val names = listOf("Pocket Pass.md", "Last Seen.md", "Refill.md")
        if (names.any { path == home(it) || path == legacy(it) }) return true
        val logs = listOf(home("Did I"), legacy("Did I"))
        return logs.any { path == it || path.startsWith("$it/") }
    }
}
