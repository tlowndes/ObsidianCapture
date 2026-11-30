package uk.tomlowndes.capture

import java.util.Locale

/**
 * One inventory row (inventory-adder-2026-11-30). [no] is global and never reused; [gone] keeps the number retired.
 */
data class InvItem(
    val no: Int, val name: String, val where: String = "", val qty: Int = 1,
    val notes: String = "", val photo: String? = null, val gone: Boolean = false,
    /** Price paid, per item (inventory-v2). Only priced items count in the total. */
    val price: Double? = null,
    val bought: java.time.LocalDate? = null,
    /** Warranty runs until this date; null means none. */
    val warrantyUntil: java.time.LocalDate? = null,
) {
    /** Total paid for this row (price × qty), or null when there's no price. */
    val lineTotal: Double? get() = price?.let { it * qty }
}

/** One category file in 99 - Meta/Inventory/, e.g. Cables.md. */
data class InvCategory(val name: String, val items: List<InvItem>, val updated: String? = null)

object Inventory {
    const val FOLDER = "99 - Meta/Inventory"
    val STARTER = listOf("Cables", "Books", "Media", "Lego", "Clothes", "Other")
    private val HEADER = listOf("No.", "Item", "Where", "Qty", "Price", "Bought", "Warranty", "Notes", "Photo")
    const val PHOTOS = "$FOLDER/Photos"

    /** Turns a number into the printed tag form, e.g. 14 -> "0014". */
    fun tag(no: Int): String = "%04d".format(Locale.UK, no)

    /** Next free number across every category, so tags stay unique. */
    fun nextNo(cats: List<InvCategory>): Int = (cats.flatMap { c -> c.items.map { it.no } }.maxOrNull() ?: 0) + 1

    /** Adds [name] to [cat] with the next global number; returns the category and the new item. */
    fun add(
        cats: List<InvCategory>, cat: String, name: String, where: String = "", qty: Int = 1, notes: String = "", photo: String? = null,
        price: Double? = null, bought: java.time.LocalDate? = null, warrantyUntil: java.time.LocalDate? = null,
    ): Pair<List<InvCategory>, InvItem> {
        val item = InvItem(nextNo(cats), name.trim(), where.trim(), qty.coerceAtLeast(1), notes.trim(), photo, false, price?.takeIf { it >= 0 }, bought, warrantyUntil)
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

    private fun String.toDateOrNull(): java.time.LocalDate? = takeIf { it.isNotBlank() }?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }

    /** Totals across the inventory: what it's worth (priced items, gone left out), and warranties ending soon. */
    data class Totals(val items: Int, val worth: Double, val priced: Int, val warrantiesSoon: List<InvItem>)

    fun totals(cats: List<InvCategory>, today: java.time.LocalDate, soonDays: Long = 60): Totals {
        val live = cats.flatMap { it.items }.filterNot { it.gone }
        return Totals(
            items = live.sumOf { it.qty },
            worth = live.sumOf { it.lineTotal ?: 0.0 },
            priced = live.count { it.price != null },
            warrantiesSoon = live.filter { w -> w.warrantyUntil?.let { !it.isBefore(today) && !it.isAfter(today.plusDays(soonDays)) } == true }
                .sortedBy { it.warrantyUntil },
        )
    }

    /** Adds an empty category (its file is created on save). Names are trimmed; a clash returns the list unchanged. */
    fun newCategory(cats: List<InvCategory>, name: String): List<InvCategory> {
        val n = name.trim()
        if (n.isEmpty() || cats.any { it.name.equals(n, true) }) return cats
        return cats + InvCategory(n, emptyList())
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
            val base = InvItem(
                no = no,
                name = cells[1].removeSuffix("(gone)").trim(),
                where = cells[2],
                qty = cells[3].toIntOrNull() ?: 1,
                notes = if (cells.size >= 9) cells[7] else cells[4],
                gone = gone,
            )
            items += if (cells.size >= 9) base.copy(
                price = cells[4].removePrefix("£").toDoubleOrNull(),
                bought = cells[5].toDateOrNull(),
                warrantyUntil = cells[6].toDateOrNull(),
                photo = cells[8].takeIf { it.isNotBlank() },
            ) else base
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
            val price = i.price?.let { "£" + "%.2f".format(Locale.UK, it) }.orEmpty()
            out += "| ${tag(i.no)} | $nm | ${i.where} | ${i.qty} | $price | ${i.bought ?: ""} | ${i.warrantyUntil ?: ""} | ${i.notes} | ${i.photo.orEmpty()} |"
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
