package uk.tomlowndes.capture

import java.time.LocalDate

/**
 * One drink in the tracker. Counts aren't kept here: water is the Habits water column, and every other drink
 * is a counter (`Coffee=3`) in the Habits log. [mg] is the caffeine per drink, 0 when not given.
 */
data class Drink(val name: String, val emoji: String = "", val mg: Int = 0, val water: Boolean = false) {
    val label get() = if (emoji.isEmpty()) name else "$emoji $name"
}

data class DrinkList(val drinks: List<Drink>, val caffeine: Boolean = false)

/**
 * The `## Drinks` section of the Habits note:
 * ```
 * ## Drinks
 * caffeine: off
 * - 💧 Water · water
 * - ☕ Coffee · 95 mg
 * ```
 * A note without it has water, coffee and Monster.
 */
object Drinks {
    const val HEADING = "## Drinks"
    val DEFAULT = DrinkList(listOf(Drink(Habits.WATER, "💧", water = true), Drink("Coffee", "☕"), Drink("Monster", "🥤")))
    val ICONS = listOf("☕", "🫖", "🥤", "🧃", "🥛", "🍺", "🍷", "💧")

    private val MG = Regex("^(\\d+)\\s*mg$", RegexOption.IGNORE_CASE)

    fun cleanName(s: String) = Habits.cleanName(s.replace("·", " "))

    fun parse(section: List<String>): DrinkList {
        var caffeine = false
        val drinks = mutableListOf<Drink>()
        for (raw in section) {
            val l = raw.trim()
            if (l.startsWith("caffeine:", ignoreCase = true)) { caffeine = l.substringAfter(':').trim().equals("on", true); continue }
            val item = Regex("^[-*]\\s+(.+)$").matchEntire(l)?.groupValues?.get(1) ?: continue
            val parts = item.split(" · ").map { it.trim() }
            // Read the emoji the same way a habit line does.
            val head = Habits.parseLine(parts[0])
            var d = Drink(head.name, head.emoji)
            parts.drop(1).forEach { p ->
                if (p.equals("water", true)) d = d.copy(water = true)
                MG.matchEntire(p)?.let { d = d.copy(mg = it.groupValues[1].toIntOrNull() ?: 0) }
            }
            if (d.name.isNotEmpty() && drinks.none { it.name.equals(d.name, true) }) drinks += d
        }
        if (drinks.isEmpty()) return DEFAULT.copy(caffeine = caffeine)
        // Water is always there, however the list was edited.
        if (drinks.none { it.water }) {
            val i = drinks.indexOfFirst { it.name.equals(Habits.WATER, true) }
            if (i >= 0) drinks[i] = drinks[i].copy(water = true) else drinks.add(0, DEFAULT.drinks.first())
        }
        return DrinkList(drinks, caffeine)
    }

    /** The section as written, heading first and a blank line last. */
    fun lines(list: DrinkList): List<String> = listOf(HEADING, "caffeine: ${if (list.caffeine) "on" else "off"}") +
        list.drinks.map { d -> "- " + listOfNotNull(d.label, "water".takeIf { d.water }, d.mg.takeIf { it > 0 }?.let { "$it mg" }).joinToString(" · ") } +
        ""

    /** The name [d] is logged under: a habit counter or an earlier entry of the same name, whatever its capitals. */
    private fun key(note: HabitsNote, day: HabitDay, d: Drink): String =
        day.counts.keys.firstOrNull { it.equals(d.name, true) }
            ?: note.all.firstOrNull { it.counter && !it.water && it.name.equals(d.name, true) }?.name
            ?: d.name

    private fun waterStep(note: HabitsNote) = (note.water?.step ?: Habits.GLASS_ML).coerceAtLeast(1)

    fun count(note: HabitsNote, d: Drink, date: LocalDate): Int {
        val day = note.day(date)
        return if (d.water) day.waterMl / waterStep(note) else day.counts[key(note, day, d)] ?: 0
    }

    /** Caffeine for [date] in mg, or 0 when the caffeine line is off. */
    fun caffeineMg(note: HabitsNote, date: LocalDate): Int =
        if (!note.drinks.caffeine) 0 else note.drinks.drinks.sumOf { it.mg * count(note, it, date) }

    /** Adds [by] drinks (-1 to undo), never going below zero. */
    fun add(v: Vault, date: LocalDate, d: Drink, by: Int = 1) {
        Habits.ensure(v)
        VaultIo.edit(v, Habits.PATH) { lines ->
            val note = Habits.parse(lines.joinToString("\n"))
            val day = note.day(date)
            val next = if (d.water) day.copy(waterMl = (day.waterMl + by * waterStep(note)).coerceAtLeast(0)) else {
                val k = key(note, day, d)
                val n = ((day.counts[k] ?: 0) + by).coerceAtLeast(0)
                day.copy(counts = if (n == 0) day.counts - k else day.counts + (k to n))
            }
            Habits.setDay(lines, next, note.all.map { it.name })
        }
    }

    /** Writes the `## Drinks` section, above the log. */
    fun write(lines: MutableList<String>, list: DrinkList) {
        val start = lines.indexOfFirst { it.trim().equals(HEADING, ignoreCase = true) }
        if (start >= 0) {
            val end = (start + 1 until lines.size).firstOrNull { lines[it].startsWith("## ") } ?: lines.size
            repeat(end - start) { lines.removeAt(start) }
            lines.addAll(start, lines(list))
        } else {
            val log = lines.indexOfFirst { it.trim().equals("## Log", ignoreCase = true) }
            if (log >= 0) lines.addAll(log, lines(list))
            else {
                while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.lastIndex)
                lines.addAll(listOf("") + lines(list))
            }
        }
    }

    /**
     * Saves the drinks list. [renames] (old name to new) moves that drink's past counts with it, and renames a
     * habit counter of the same name, so the two stay one count.
     */
    fun save(v: Vault, list: DrinkList, renames: Map<String, String> = emptyMap()) {
        Habits.ensure(v)
        VaultIo.edit(v, Habits.PATH) { lines ->
            // Water keeps its own column and its own habit, whatever the drink is called.
            val water = Habits.parse(lines.joinToString("\n")).drinks.drinks.firstOrNull { it.water }?.name
            val moved = renames.filterKeys { !it.equals(water, true) }
            if (moved.isNotEmpty()) Habits.renameCounter(lines, moved)
            write(lines, list)
        }
    }
}
