package uk.tomlowndes.capture

import java.util.Locale

/**
 * One inventory row (inventory-adder-2026-11-30). [no] is global and never reused; [gone] keeps the number retired.
 */
data class InvItem(
    val no: Int, val name: String, val where: String = "", val qty: Int = 1,
    val notes: String = "", val photo: String? = null, val gone: Boolean = false,
)

/** One category file in 99 - Meta/Inventory/, e.g. Cables.md. */
data class InvCategory(val name: String, val items: List<InvItem>, val updated: String? = null)

object Inventory {
    const val FOLDER = "99 - Meta/Inventory"
    val STARTER = listOf("Cables", "Books", "Media", "Lego", "Clothes", "Other")
    private val HEADER = listOf("No.", "Item", "Where", "Qty", "Notes")

    /** Turns a number into the printed tag form, e.g. 14 -> "0014". */
    fun tag(no: Int): String = "%04d".format(Locale.UK, no)

    /** Next free number across every category, so tags stay unique. */
    fun nextNo(cats: List<InvCategory>): Int = (cats.flatMap { c -> c.items.map { it.no } }.maxOrNull() ?: 0) + 1

    /** Adds [name] to [cat] with the next global number; returns the category and the new item. */
    fun add(cats: List<InvCategory>, cat: String, name: String, where: String = "", qty: Int = 1, notes: String = "", photo: String? = null): Pair<List<InvCategory>, InvItem> {
        val item = InvItem(nextNo(cats), name.trim(), where.trim(), qty.coerceAtLeast(1), notes.trim(), photo)
        val target = cats.firstOrNull { it.name.equals(cat, true) } ?: InvCategory(cat, emptyList())
        val rest = cats.filterNot { it.name.equals(cat, true) }
        return (rest + target.copy(items = target.items + item)) to item
    }

    /** Replaces the item with the same number wherever it sits. */
    fun edit(cats: List<InvCategory>, item: InvItem): List<InvCategory> =
        cats.map { c -> c.copy(items = c.items.map { if (it.no == item.no) item else it }) }

    /** Marks an item gone. The number stays, so a printed tag never points at a different item. */
    fun markGone(cats: List<InvCategory>, no: Int): List<InvCategory> =
        cats.map { c -> c.copy(items = c.items.map { if (it.no == no) it.copy(gone = true) else it }) }

    /** Moves an item to another category, keeping its number. */
    fun move(cats: List<InvCategory>, no: Int, to: String): List<InvCategory> {
        val item = cats.flatMap { it.items }.firstOrNull { it.no == no } ?: return cats
        val stripped = cats.map { c -> c.copy(items = c.items.filterNot { it.no == no }) }
        return stripped.map { c ->
            if (c.name.equals(to, true)) c.copy(items = c.items + item) else c
        }.let { if (it.any { c -> c.name.equals(to, true) }) it else it + InvCategory(to, listOf(item)) }
    }

    /** Search by number (with or without leading zeros), name, where or notes. Gone items are left out unless [withGone]. */
    fun search(cats: List<InvCategory>, query: String, withGone: Boolean = false): List<InvItem> {
        val q = query.trim().lowercase(Locale.UK)
        if (q.isEmpty()) return emptyList()
        val asNo = q.trimStart('0').toIntOrNull()
        return cats.flatMap { it.items }
            .filter { withGone || !it.gone }
            .filter { i ->
                (asNo != null && i.no == asNo) ||
                    i.name.lowercase(Locale.UK).contains(q) ||
                    i.where.lowercase(Locale.UK).contains(q) ||
                    i.notes.lowercase(Locale.UK).contains(q)
            }
            .sortedBy { it.no }
    }

    /** Parses a category file. Rows that aren't table rows are ignored, so hand edits in Obsidian survive. */
    fun parse(name: String, text: String): InvCategory {
        val lines = text.replace("\r\n", "\n").split("\n")
        val updated = Md.fmGet(lines, "updated")
        val items = mutableListOf<InvItem>()
        for (l in Md.fmBody(lines)) {
            val t = l.trim()
            if (!t.startsWith("|") || t.startsWith("|---") || t.startsWith("| No.")) continue
            val cells = t.trim('|').split("|").map { it.trim() }
            if (cells.size < 5) continue
            val no = cells[0].toIntOrNull() ?: continue
            val gone = cells[1].endsWith("(gone)")
            items += InvItem(
                no = no,
                name = cells[1].removeSuffix("(gone)").trim(),
                where = cells[2],
                qty = cells[3].toIntOrNull() ?: 1,
                notes = cells[4],
                gone = gone,
            )
        }
        return InvCategory(name, items, updated)
    }

    /** Renders a category as frontmatter plus a table. Gone items keep their row with "(gone)" after the name. */
    fun render(c: InvCategory): String {
        val out = mutableListOf("---", "type: inventory", "category: ${c.name}")
        c.updated?.let { out += "updated: $it" }
        out += "---"
        out += "# ${c.name}"
        out += ""
        out += "| ${HEADER.joinToString(" | ")} |"
        out += "|---|---|---|---|---|"
        c.items.sortedBy { it.no }.forEach { i ->
            val nm = if (i.gone) "${i.name} (gone)" else i.name
            out += "| ${tag(i.no)} | $nm | ${i.where} | ${i.qty} | ${i.notes} |"
        }
        return out.joinToString("\n").trimEnd() + "\n"
    }
}

/** Reads and writes the category files in the vault. Starter categories are created on first open. */
object InventoryStore {
    private val writing = Any()

    fun path(cat: String) = "${Inventory.FOLDER}/${cat.trim()}.md"

    fun loadAll(v: Vault): List<InvCategory> {
        if (v.entry(Inventory.FOLDER) == null) {
            v.mkdirs(Inventory.FOLDER)
            Inventory.STARTER.forEach { save(v, InvCategory(it, emptyList())) }
        }
        return v.list(Inventory.FOLDER)
            .filter { !it.isDir && it.name.endsWith(".md") }
            .mapNotNull { e ->
                val name = e.name.removeSuffix(".md")
                v.read(path(name))?.let { Inventory.parse(name, it) }
            }
            .sortedBy { it.name.lowercase(Locale.UK) }
    }

    /** Writes one category file, one write at a time, so quick edits don't race on the same temp file. */
    fun save(v: Vault, c: InvCategory) {
        synchronized(writing) {
            val text = Inventory.render(c.copy(updated = java.time.LocalDate.now().toString()))
            val p = path(c.name)
            if (v.entry(p) == null) { v.mkdirs(Inventory.FOLDER); VaultIo.write(v, v.create(Inventory.FOLDER, c.name.trim(), "md"), text) }
            else VaultIo.write(v, p, text)
        }
    }
}
