package uk.tomlowndes.capture

import org.json.JSONObject
import java.time.LocalDate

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
    val suggestedFolder: String?,
    val linkedFrom: List<String>,
    val backlinkChoices: List<String>,
)

/** A move Sort notes made, so Undo can put the note back in [from]'s folder. */
data class SortMove(val from: String, val to: String)

/**
 * The queue for Sort notes. Reads the vault through [Vault], so phone and Windows share it.
 * Notes in 99 - Meta, hidden (dot) folders and notes sorted this visit are never queued. A kept note stays hidden;
 * a kept old note comes back once a year to ask if it's still relevant.
 */
object SortNotes {
    private val CREATED = Regex("""(?m)^created:\s*(\d{4}-\d{2}-\d{2})""")
    private const val READ_LATER_DIR = "01 - Inbox/"
    private const val KEPT = "sortKept"
    private const val LINKS_HEAD = "## Links"

    /** Trash is a folder in the vault, so a note sent here can be moved back. Nothing is deleted. */
    const val TRASH = "99 - Meta/Sort trash"
    const val ARCHIVE = "99 - Meta/Archive"


    /** Vault-backed queue: every note the rules let through, read through [v]. */
    fun queue(v: Vault, tab: SortTab, today: LocalDate, seen: Set<String> = emptySet(), kept: Map<String, LocalDate> = emptyMap(), limit: Int = 50): List<SortItem> =
        queue(v.notes { p -> p.split("/").any { it.startsWith(".") } || !TriageRules.isTriageable(p) }, { v.read(it, 8_000) }, tab, today, seen, kept, limit)

    /** The queue from a list of notes and a reader, so the rules test without a vault. */
    fun queue(all0: List<VaultNote>, read: (String) -> String?, tab: SortTab, today: LocalDate, seen: Set<String> = emptySet(), kept: Map<String, LocalDate> = emptyMap(), limit: Int = 50): List<SortItem> {
        // Quick Task lives in the Inbox but is the task list, not a note to sort: Archive or Trash would lose it.
        val notes = all0.filter { it.path != VaultTasks.QUICK_TASK && it.path !in seen && !isKeptNow(it.path, kept, today, all0, read) }
        val bodies = notes.associate { it.path to (read(it.path) ?: "") }
        val folderNames = notes.map { it.path.substringBeforeLast('/', "").substringAfterLast('/') }.filter { it.isNotBlank() }.toSet()
        val knownTags = bodies.values.flatMap { TriageRules.tags(it) }.toSet()
        val titles = notes.map { it.path.substringAfterLast('/').removeSuffix(".md") }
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
                suggestedFolder = suggestFolder(title, body, folderNames),
                linkedFrom = TriageRules.linkedFrom(n.path, bodies),
                backlinkChoices = backlinkChoices(title, titles - title),
            )
        }.sortedByDescending { notes.first { x -> x.path == it.path }.modified }.take(limit)
    }

    /** Tab counts for the header, e.g. "Read later 4". */
    fun counts(v: Vault, today: LocalDate, seen: Set<String> = emptySet(), kept: Map<String, LocalDate> = emptyMap()): Map<SortTab, Int> =
        SortTab.entries.associateWith { queue(v, it, today, seen, kept).size }

    /**
     * The folder whose name appears in the title or opening text, or null. The suggestion for "Move to".
     * Only folders named in [folders] count, so a folder that doesn't exist is never suggested.
     */
    fun suggestFolder(title: String, body: String, folders: Collection<String>): String? {
        val words = (title + " " + body.take(400)).lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }.toSet()
        return folders.filter { f ->
            val name = f.substringAfterLast('/').lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
            name.isNotEmpty() && name.all { it in words }
        }.maxByOrNull { it.length }
    }

    /** Up to three other note titles that share a word with [title], for Add backlink. */
    fun backlinkChoices(title: String, others: Collection<String>): List<String> {
        val words = title.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length > 3 }.toSet()
        return others.filter { o -> o.lowercase().split(Regex("[^a-z0-9]+")).any { it in words } }.sorted().take(3)
    }

    /** [body] with `- [[target]]` added under "## Links", creating that heading if missing. Unchanged if already linked. */
    fun addBacklink(body: String, target: String): String {
        val line = "- [[$target]]"
        if (body.lines().any { it.trim() == line }) return body
        val lines = body.trimEnd().lines().toMutableList()
        val head = lines.indexOfFirst { it.trim() == LINKS_HEAD }
        if (head < 0) return (lines + listOf("", LINKS_HEAD, line)).joinToString("\n") + "\n"
        var at = head + 1
        while (at < lines.size && !lines[at].startsWith("## ")) at++
        lines.add(at, line)
        return lines.joinToString("\n") + "\n"
    }

    /** Folder the note sits in, e.g. "05 - Resources" for "05 - Resources/Garden.md". */
    fun folderOf(path: String): String = path.substringBeforeLast('/', "")

    /** Kept notes and the date each was kept, from the capture config JSON. */
    fun kept(json: String?): Map<String, LocalDate> {
        val o = json?.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return emptyMap()
        val k = o.optJSONObject(KEPT) ?: return emptyMap()
        return k.keys().asSequence().mapNotNull { key ->
            runCatching { key to LocalDate.parse(k.getString(key)) }.getOrNull()
        }.toMap()
    }

    /** [json] with [path] kept on [today], other keys left as they are. */
    fun withKept(json: String?, path: String, today: LocalDate): String {
        val o = json?.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        val k = o.optJSONObject(KEPT) ?: JSONObject()
        k.put(path, today.toString())
        o.put(KEPT, k)
        return o.toString(2)
    }

    /** A kept note stays hidden, except an old one that was kept more than a year ago, which asks again. */
    private fun isKeptNow(path: String, kept: Map<String, LocalDate>, today: LocalDate, all: List<VaultNote>, read: (String) -> String?): Boolean {
        val at = kept[path] ?: return false
        val old = TriageRules.isOld(CREATED.find(read(path).orEmpty())?.groupValues?.get(1)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }, today)
        return !(old && at.plusDays(TriageRules.OLD_AFTER_DAYS).isBefore(today))
    }

    /** Keeps [path] in the capture config so it stays hidden; the change goes to the vault file. */
    fun keep(v: Vault, path: String, today: LocalDate) {
        if (v.entry(DeckConfig.PATH) == null) {
            v.mkdirs(DeckConfig.PATH.substringBeforeLast('/'))
            v.create(DeckConfig.PATH.substringBeforeLast('/'), DeckConfig.PATH.substringAfterLast('/').removeSuffix(".json"), "json")
        }
        VaultIo.write(v, DeckConfig.PATH, withKept(v.read(DeckConfig.PATH), path, today))
    }

    /** Puts a moved note back where it was. Returns the path it ended up at. */
    fun undo(v: Vault, m: SortMove): String = v.move(m.to, folderOf(m.from))

    /** Folders a note can move to: the roots and their direct subfolders, under Area, Projects and Resources. */
    fun folders(v: Vault): List<String> {
        val roots = listOf("02 - Area", "03 - Projects", "05 - Resources")
        return roots.flatMap { r -> listOf(r) + v.list(r).filter { it.isDir }.map { "$r/${it.name}" } }.sorted()
    }
}
