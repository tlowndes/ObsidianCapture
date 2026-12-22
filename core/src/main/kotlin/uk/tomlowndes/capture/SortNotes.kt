package uk.tomlowndes.capture

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The three tabs of Sort notes (hangar-triage-v2). */
enum class SortTab(val label: String) { READ_LATER("Read later"), OLD("Old"), NO_TAGS("No tags") }

/** One card in Sort notes: what the screen shows and what its buttons need. */
data class SortItem(
    val path: String,
    val title: String,
    val excerpt: String,
    val old: Boolean,
    val untagged: Boolean,
    val suggestedTags: List<String>,
    val linkedFrom: List<String>,
)

/**
 * The queue for Sort notes. Reads the vault through [Vault], so phone and Windows share it.
 * Notes in 99 - Meta, hidden (dot) folders and notes ticked as seen are never queued.
 */
object SortNotes {
    private val CREATED = Regex("""(?m)^created:\s*(\d{4}-\d{2}-\d{2})""")
    private const val READ_LATER_DIR = "01 - Inbox/"

    /** Trash is a folder in the vault, so a note sent here can be moved back. Nothing is deleted. */
    const val TRASH = "99 - Meta/Sort trash"

    /** Vault-backed queue: every note the rules let through, read through [v]. */
    fun queue(v: Vault, tab: SortTab, today: LocalDate, seen: Set<String> = emptySet(), limit: Int = 50): List<SortItem> =
        queue(v.notes { p -> p.split("/").any { it.startsWith(".") } || !TriageRules.isTriageable(p) }, { v.read(it, 8_000) }, tab, today, seen, limit)

    /** The queue from a list of notes and a reader, so the rules test without a vault. */
    fun queue(all0: List<VaultNote>, read: (String) -> String?, tab: SortTab, today: LocalDate, seen: Set<String> = emptySet(), limit: Int = 50): List<SortItem> {
        val notes = all0.filter { it.path !in seen }
        val bodies = notes.associate { it.path to (read(it.path) ?: "") }
        val all = notes.associate { it.path to (bodies[it.path] ?: "") }
        val folderNames = notes.map { it.path.substringBeforeLast('/', "").substringAfterLast('/') }.filter { it.isNotBlank() }.toSet()
        val knownTags = all.values.flatMap { TriageRules.tags(it) }.toSet()
        return notes.mapNotNull { n ->
            val body = bodies[n.path].orEmpty()
            val created = CREATED.find(body)?.groupValues?.get(1)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val old = TriageRules.isOld(created, today)
            val untagged = TriageRules.isUntagged(body)
            val inRead = n.path.startsWith(READ_LATER_DIR)
            val keep = when (tab) {
                SortTab.READ_LATER -> inRead || TriageRules.tags(body).contains("readlater")
                SortTab.OLD -> old
                SortTab.NO_TAGS -> untagged
            }
            if (!keep) return@mapNotNull null
            val title = n.path.substringAfterLast('/').removeSuffix(".md")
            SortItem(
                path = n.path,
                title = title,
                excerpt = body.lines().filter { it.isNotBlank() && !it.startsWith("---") && !it.startsWith("#") }.take(2).joinToString(" ").take(200),
                old = old,
                untagged = untagged,
                suggestedTags = if (untagged) TriageRules.suggestTags(title, body, knownTags, folderNames) else emptyList(),
                linkedFrom = TriageRules.linkedFrom(n.path, all),
            )
        }.sortedByDescending { notes.first { x -> x.path == it.path }.modified }.take(limit)
    }

    /** Tab counts for the header, e.g. "Read later 4". */
    fun counts(v: Vault, today: LocalDate, seen: Set<String> = emptySet()): Map<SortTab, Int> =
        SortTab.entries.associateWith { queue(v, it, today, seen).size }
}
