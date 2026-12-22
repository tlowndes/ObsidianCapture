package uk.tomlowndes.capture

import java.time.LocalDate

/**
 * Triage in Hangar (hangar-triage-v2): the rules behind the one-card-at-a-time sorter.
 * Pure functions over note text and dates, so the phone and Windows share them.
 * Notes in "99 - Meta" are never triaged or backlinked (they're read as lists by other features).
 */
object TriageRules {
    /** A note is old when it was created more than a year before today. */
    const val OLD_AFTER_DAYS = 365L

    private val WIKI_LINK = Regex("""\[\[([^\]|#]+)""")
    private val TAG = Regex("""(?<![\w/])#([A-Za-z][\w-]*)""")

    /** Notes under this folder are kept out of triage and backlinks. */
    private const val META_FOLDER = "99 - Meta/"

    fun isTriageable(path: String): Boolean = !path.startsWith(META_FOLDER)

    /** True when the note's created date is more than [OLD_AFTER_DAYS] before [today]. */
    fun isOld(created: LocalDate?, today: LocalDate): Boolean =
        created != null && created.plusDays(OLD_AFTER_DAYS).isBefore(today)

    /** Tags in the body, lower case, without the #. */
    fun tags(body: String): Set<String> =
        TAG.findAll(body).map { it.groupValues[1].lowercase() }.toSet()

    /** A note with no tags at all. */
    fun isUntagged(body: String): Boolean = tags(body).isEmpty()

    /**
     * Suggests tags for an untagged note: known tags whose words appear in the title or opening text.
     * Tags that match a folder name score highest. No AI, so the list is short and explainable.
     */
    fun suggestTags(title: String, body: String, knownTags: Collection<String>, folderNames: Collection<String>): List<String> {
        val words = (title + " " + body.take(400)).lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }.toSet()
        val folders = folderNames.map { it.lowercase() }.toSet()
        return knownTags
            .map { it.lowercase() }
            .distinct()
            .map { tag -> tag to (if (tag in folders) 2 else 0) + (if (tag in words) 1 else 0) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { it.first }
            .take(3)
    }

    /** Titles of the notes that link to [target] with [[wiki links]]. Ignores the note itself. */
    fun linkedFrom(target: String, notes: Map<String, String>): List<String> =
        notes.filter { (path, body) ->
            path != target && WIKI_LINK.findAll(body).any { it.groupValues[1].trim().equals(target.substringAfterLast('/').removeSuffix(".md"), ignoreCase = true) }
        }.keys.map { it.substringAfterLast('/').removeSuffix(".md") }.sorted()

    /** The line to add for a backlink, as Obsidian shows it: a wiki link to [source], kept out of Meta notes. */
    fun backlinkLine(source: String): String = "- [[${source.substringAfterLast('/').removeSuffix(".md")}]]"
}
