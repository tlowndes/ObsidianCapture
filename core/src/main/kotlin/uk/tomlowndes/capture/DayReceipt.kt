package uk.tomlowndes.capture

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random

/** A drink line on a receipt; [litres] is only set for water. */
data class Poured(val name: String, val count: Int, val litres: String? = null)

/** What happened on [date]. [moved] is tasks put off from that day, [mood] is 1 to 5. */
data class DayData(
    val date: LocalDate, val tasks: List<String> = emptyList(), val quests: Int = 0, val focusMin: Int = 0,
    val drinks: List<Poured> = emptyList(), val caffeineMg: Int = 0, val moved: Int = 0, val allTomorrow: Boolean = true,
    val mood: Int? = null,
)

/** The switches on the Day Receipt screen. Mood is off, as printed receipts get left lying about. */
data class ReceiptOptions(
    val tasks: Boolean = true, val names: Boolean = true, val quests: Boolean = true, val focus: Boolean = true,
    val drinks: Boolean = true, val moved: Boolean = true, val mood: Boolean = false, val total: Boolean = true,
)

/** How full the day was, which picks the list the total word comes from. */
enum class DaySize(val title: String) { QUIET("Quiet"), NORMAL("Normal"), BIG("Big") }

/**
 * The Day Receipt (day-receipt-v1): a day written as till receipt lines, [WIDTH] characters wide, so it reads the
 * same on screen, on paper and in a code block in Obsidian.
 */
object DayReceipt {
    const val WIDTH = 32
    const val MAX_NAMES = 3
    val RULE = "-".repeat(WIDTH)

    private val HEAD_DATE = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.UK)
    private val MOODS = listOf("ROUGH", "MEH", "OKAY", "GOOD", "GREAT")

    /** Until 4am you're still on the day before. */
    fun dayOf(now: LocalDateTime): LocalDate = if (now.hour < 4) now.toLocalDate().minusDays(1) else now.toLocalDate()

    /** Pulls the day together from what the app already keeps. */
    fun gather(
        date: LocalDate, done: List<DoneTask>, quests: List<QuestDay>, focus: List<FocusSession>, habits: HabitsNote,
        moved: Int = 0, allTomorrow: Boolean = true,
    ): DayData = DayData(
        date = date,
        tasks = done.filter { it.done == date }.map { plain(it.text) }.filter { it.isNotEmpty() },
        quests = quests.count { it.state == QuestState.DONE && it.doneAt?.let { at -> dayOf(at) } == date },
        focusMin = focus.filter { dayOf(it.at) == date }.sumOf { it.minutes },
        drinks = habits.drinks.drinks.mapNotNull { d ->
            val n = Drinks.count(habits, d, date)
            if (n <= 0) null else Poured(d.name, n, if (d.water) "${Habits.litres(habits.day(date).waterMl)} L" else null)
        },
        caffeineMg = Drinks.caffeineMg(habits, date),
        moved = moved,
        allTomorrow = allTomorrow,
        mood = Mood.of(habits.day(date)),
    )

    /** A task's words without its tags, links or anything that would break the code block. */
    fun plain(text: String) = Md.plainWiki(text).replace(Regex("(^|\\s)#[\\p{L}\\p{N}_/-]+"), " ")
        .replace("```", "").replace(Regex("\\[[ xX-]?]"), "").replace(Regex("\\s+"), " ").trim()

    fun size(d: DayData): DaySize {
        val points = d.tasks.size + d.quests + d.focusMin / 30
        return when { points < 2 -> DaySize.QUIET; points >= 8 -> DaySize.BIG; else -> DaySize.NORMAL }
    }

    fun centre(s: String) = " ".repeat(maxOf(0, (WIDTH - s.length) / 2)) + s

    /** [left] and [right] pushed to the two edges, or on two lines when they don't fit on one. */
    fun edges(left: String, right: String): List<String> =
        if (left.length + right.length < WIDTH) listOf(left + " ".repeat(WIDTH - left.length - right.length) + right)
        else listOf(left, right.padStart(WIDTH))

    fun cut(s: String, max: Int) = if (s.length <= max) s else s.take(max - 1).trimEnd() + "…"

    private fun count(n: Int, what: String) = cut("${n.toString().padEnd(2)} $what", WIDTH)

    /** The receipt. Anything with nothing in it is left out. */
    fun build(d: DayData, o: ReceiptOptions, number: Int, total: String): List<String> {
        val work = buildList {
            if (o.tasks && d.tasks.isNotEmpty()) {
                add(count(d.tasks.size, if (d.tasks.size == 1) "TASK DONE" else "TASKS DONE"))
                if (o.names) {
                    d.tasks.take(MAX_NAMES).forEach { add("     " + cut(it, WIDTH - 5)) }
                    if (d.tasks.size > MAX_NAMES) add("     + ${d.tasks.size - MAX_NAMES} more")
                }
            }
            if (o.quests && d.quests > 0) addAll(edges(count(d.quests, if (d.quests == 1) "SIDE QUEST" else "SIDE QUESTS"), "DONE"))
            if (o.focus && d.focusMin > 0) add("${Recaps.hours(d.focusMin)} FOCUS")
        }
        val drinks = if (!o.drinks || d.drinks.isEmpty()) emptyList() else buildList {
            add("DRINKS")
            d.drinks.forEach { p ->
                val left = count(p.count, p.name.uppercase(Locale.UK))
                if (p.litres == null) add(left) else addAll(edges(left, p.litres))
            }
            if (d.caffeineMg > 0) addAll(edges("CAFFEINE", "${d.caffeineMg} mg"))
        }
        val void = if (!o.moved || d.moved <= 0) emptyList() else listOf(
            "VOID",
            count(d.moved, (if (d.moved == 1) "TASK" else "TASKS") + " MOVED " + if (d.allTomorrow) "TO TOMORROW" else "ON"),
        )
        val mood = d.mood?.takeIf { o.mood && it in 1..5 }?.let { edges("MOOD", MOODS[it - 1]) }.orEmpty()
        val sections = listOf(work, drinks, void, mood).filter { it.isNotEmpty() }

        return buildList {
            add(centre("FLIGHT DECK"))
            add(centre(d.date.format(HEAD_DATE).uppercase(Locale.UK)))
            add(centre("Receipt no. %04d".format(Locale.UK, number)))
            add(RULE)
            if (sections.isEmpty()) { add(centre("Nothing rung up today")); add(RULE) }
            sections.forEach { addAll(it); add(RULE) }
            if (o.total) { addAll(edges("TOTAL", total)); add("") }
            add(centre("Served by: yourself"))
            add(centre("Thank you, come again"))
        }
    }

    // ---- the week ----

    private const val BAR = 14
    private val DM = DateTimeFormatter.ofPattern("d MMM", Locale.UK)

    fun weekSize(w: WeekTotals): DaySize {
        val points = w.tasksDone + w.quests + w.focusMin / 30
        return when { points < 8 -> DaySize.QUIET; points >= 35 -> DaySize.BIG; else -> DaySize.NORMAL }
    }

    /** The busiest day, or failing that the drink there was most of. Null for an empty week. */
    fun itemOfWeek(w: WeekTotals, o: ReceiptOptions): String? {
        val best = w.perDay.maxByOrNull { it.second }?.takeIf { o.tasks && it.second > 0 }
        if (best != null) {
            val day = best.first.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.UK).uppercase(Locale.UK)
            return "$day, ${best.second} ${if (best.second == 1) "TASK" else "TASKS"}"
        }
        return w.drinks.maxByOrNull { it.count }?.takeIf { o.drinks }?.let { "${it.name.uppercase(Locale.UK)}, ${it.count} OF THEM" }
    }

    /** The weekly receipt. [w] runs from Monday, so midweek it's the week so far. */
    fun buildWeek(w: WeekTotals, o: ReceiptOptions, number: Int, total: String): List<String> {
        val sunday = w.from.plusDays(6)
        val first = if (w.from.month == sunday.month) "${w.from.dayOfMonth}" else w.from.format(DM)
        val work = buildList {
            if (o.tasks && w.tasksDone > 0) add(count(w.tasksDone, if (w.tasksDone == 1) "TASK DONE" else "TASKS DONE"))
            if (o.quests && w.quests > 0) addAll(edges(count(w.quests, if (w.quests == 1) "SIDE QUEST" else "SIDE QUESTS"), "DONE"))
            if (o.focus && w.focusMin > 0) add("${Recaps.hours(w.focusMin)} FOCUS")
        }
        val drinks = if (!o.drinks || w.drinks.isEmpty()) emptyList() else listOf("DRINKS") + w.drinks.flatMap { p ->
            val left = count(p.count, p.name.uppercase(Locale.UK))
            if (p.litres == null) listOf(left) else edges(left, p.litres)
        }
        val most = w.perDay.maxOfOrNull { it.second } ?: 0
        val bars = if (!o.tasks || most == 0) emptyList() else listOf("TASKS DONE BY DAY") + w.perDay.map { (d, n) ->
            val length = if (most <= BAR) n else if (n == 0) 0 else maxOf(1, n * BAR / most)
            val name = d.dayOfWeek.name.take(3)
            if (n == 0) name else "$name  " + "█".repeat(length).padEnd(BAR) + " " + n.toString().padStart(3)
        }
        val item = itemOfWeek(w, o)?.let { listOf("ITEM OF THE WEEK", "   " + cut(it, WIDTH - 3)) }.orEmpty()
        val sections = listOf(work, drinks, bars, item).filter { it.isNotEmpty() }

        return buildList {
            add(centre("FLIGHT DECK"))
            add(centre("WEEKLY RECEIPT"))
            add(centre("$first - ${sunday.format(DM)} ${sunday.year}".uppercase(Locale.UK)))
            add(centre("Receipt no. %04d".format(Locale.UK, number)))
            add(RULE)
            if (sections.isEmpty()) { add(centre("Nothing rung up this week")); add(RULE) }
            sections.forEach { addAll(it); add(RULE) }
            if (o.total) { addAll(edges("TOTAL", total)); add("") }
            add(centre("Served by: yourself"))
            add(centre("Thank you, come again"))
        }
    }

    /** The lines drawn heavier, on screen and on paper. */
    fun bold(line: String) = line.trim().let { it == "FLIGHT DECK" || it == "WEEKLY RECEIPT" || it.startsWith("TOTAL ") || it == "TOTAL" }

    // ---- the total word ----

    val STARTER_WORDS = """
        # Total words

        The word at the bottom of a Day Receipt. Add your own, one per line.

        ## Quiet
        - RESTED
        - BARE MINIMUM, STILL COUNTS
        - TOMORROW'S PROBLEM

        ## Normal
        - DECENT
        - SOUND
        - NOT BAD AT ALL

        ## Big
        - SHOWING OFF
        - ABSOLUTE SCENES
    """.trimIndent() + "\n"

    fun words(text: String, size: DaySize): List<String> {
        var at: DaySize? = null
        val found = mutableListOf<String>()
        text.split("\n").forEach { raw ->
            val l = raw.trim()
            if (l.startsWith("## ")) { at = DaySize.entries.firstOrNull { it.title.equals(l.removePrefix("## ").trim(), true) }; return@forEach }
            if (at == size && (l.startsWith("- ") || l.startsWith("* "))) l.drop(2).trim().takeIf { it.isNotEmpty() }?.let { found += cut(it.uppercase(Locale.UK), WIDTH) }
        }
        return found
    }

    /** A word for [size], never the same as [previous] while there's another to choose. The same all day. */
    fun pickWord(list: List<String>, previous: String?, date: LocalDate, size: DaySize): String {
        val all = list.ifEmpty { words(STARTER_WORDS, size) }
        val others = all.filter { it != previous }.ifEmpty { all }
        return others.random(Random(date.toEpochDay() * 31 + size.ordinal))
    }
}

/** One receipt as kept in a monthly note; [week] receipts are dated by their Monday. */
data class SavedReceipt(val date: LocalDate, val week: Boolean, val lines: List<String>) {
    val number get() = lines.firstNotNullOfOrNull { Regex("Receipt no\\. (\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() }
    val total: String? get() {
        val i = lines.indexOfFirst { it.startsWith("TOTAL") }
        if (i < 0) return null
        return lines[i].removePrefix("TOTAL").trim().ifEmpty { lines.getOrNull(i + 1)?.trim() }
    }
}

/**
 * `99 - Meta/Day receipts/2026-12.md`: one note a month, a heading per day (or week) and the receipt in a code
 * block, so it still looks like a receipt in Obsidian. Making one again replaces that day's copy. No tasks are
 * ever written here.
 */
object ReceiptBook {
    const val DIR = "${FlightNotes.DIR}/Day receipts"
    const val WORDS = "$DIR/Total words.md"

    private val HEAD = Regex("^## (Week )?(\\d{4}-\\d{2}-\\d{2})\\b.*$")
    private val MONTH_NOTE = Regex("^\\d{4}-\\d{2}\\.md$")
    private val DOW = DateTimeFormatter.ofPattern("EEE", Locale.UK)

    fun path(date: LocalDate) = "$DIR/%04d-%02d.md".format(Locale.UK, date.year, date.monthValue)

    fun heading(date: LocalDate, week: Boolean) = if (week) "## Week $date" else "## $date ${date.format(DOW)}"

    fun parse(text: String): List<SavedReceipt> {
        val out = mutableListOf<SavedReceipt>()
        var head: Pair<LocalDate, Boolean>? = null
        var body: MutableList<String>? = null
        text.split("\n").forEach { raw ->
            val line = raw.trimEnd('\r')
            val open = body
            when {
                open != null && line.startsWith("```") -> { head?.let { out += SavedReceipt(it.first, it.second, open) }; head = null; body = null }
                open != null -> open += line
                line.startsWith("## ") -> head = HEAD.matchEntire(line)?.let { m ->
                    runCatching { LocalDate.parse(m.groupValues[2]) to m.groupValues[1].isNotEmpty() }.getOrNull()
                }
                head != null && line.startsWith("```") -> body = mutableListOf()
            }
        }
        return out
    }

    /** Puts [r] in its month's lines: over that day's copy, or in date order. */
    fun put(lines: MutableList<String>, r: SavedReceipt) {
        fun headAt(i: Int) = HEAD.matchEntire(lines[i].trimEnd('\r'))?.let { it.groupValues[2] to it.groupValues[1].isNotEmpty() }
        val block = listOf(heading(r.date, r.week), "```") + r.lines + listOf("```", "")
        val heads = lines.indices.filter { headAt(it) != null }
        val mine = heads.firstOrNull { headAt(it) == r.date.toString() to r.week }
        if (mine != null) {
            // Only up to the end of its code block, so a note written under it is kept.
            val open = (mine + 1 until lines.size).firstOrNull { lines[it].startsWith("```") }
            val close = open?.let { o -> (o + 1 until lines.size).firstOrNull { lines[it].startsWith("```") } }
            var end = (close ?: mine) + 1
            if (end < lines.size && lines[end].isBlank()) end++
            repeat(end - mine) { lines.removeAt(mine) }
            lines.addAll(mine, block)
            return
        }
        val later = heads.firstOrNull { headAt(it)!!.first > r.date.toString() }
        if (later != null) lines.addAll(later, block)
        else {
            while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.lastIndex)
            if (lines.isNotEmpty()) lines.add("")
            lines.addAll(block)
        }
    }

    /** Every saved receipt, newest first. */
    fun all(v: Vault): List<SavedReceipt> {
        if (v.entry(DIR) == null) return emptyList()
        return v.list(DIR).filter { !it.isDir && MONTH_NOTE.matches(it.name) }
            .flatMap { parse(v.read("$DIR/${it.name}").orEmpty()) }
            .sortedWith(compareByDescending<SavedReceipt> { it.date }.thenBy { it.week })
    }

    fun save(v: Vault, r: SavedReceipt) {
        val path = path(r.date)
        if (v.entry(path) == null) {
            v.mkdirs(DIR)
            VaultIo.write(v, v.create(DIR, nameOf(path).removeSuffix(".md"), "md"), "# Day receipts ${nameOf(path).removeSuffix(".md")}\n")
        }
        VaultIo.edit(v, path) { put(it, r) }
    }

    /** The number this receipt prints: the one it already has, or the next in the book. */
    fun number(saved: List<SavedReceipt>, date: LocalDate, week: Boolean): Int =
        saved.firstOrNull { it.date == date && it.week == week }?.number ?: ((saved.mapNotNull { it.number }.maxOrNull() ?: 0) + 1)

    private fun wordsText(v: Vault): String {
        if (v.entry(WORDS) == null) {
            v.mkdirs(DIR)
            VaultIo.write(v, v.create(DIR, "Total words", "md"), DayReceipt.STARTER_WORDS)
        }
        return VaultIo.read(v, WORDS)
    }

    /** Builds the week's receipt and saves it over any earlier copy for that week. */
    fun makeWeek(v: Vault, w: WeekTotals, o: ReceiptOptions): SavedReceipt {
        val saved = all(v)
        val size = DayReceipt.weekSize(w)
        val list = DayReceipt.words(wordsText(v), size)
        val kept = saved.firstOrNull { it.date == w.from && it.week }?.total?.takeIf { it in list }
        val previous = saved.firstOrNull { it.week && it.date.isBefore(w.from) }?.total
        val word = kept ?: DayReceipt.pickWord(list, previous, w.from, size)
        val r = SavedReceipt(w.from, true, DayReceipt.buildWeek(w, o, number(saved, w.from, true), word))
        save(v, r)
        return r
    }

    /** Builds [d]'s receipt and saves it over any earlier copy for that day. */
    fun make(v: Vault, d: DayData, o: ReceiptOptions): SavedReceipt {
        val saved = all(v)
        val size = DayReceipt.size(d)
        val list = DayReceipt.words(wordsText(v), size)
        // Keep the day's word while it still suits the day; otherwise choose, avoiding the last receipt's.
        val kept = saved.firstOrNull { it.date == d.date && !it.week }?.total?.takeIf { it in list }
        val previous = saved.firstOrNull { !it.week && it.date.isBefore(d.date) }?.total
        val word = kept ?: DayReceipt.pickWord(list, previous, d.date, size)
        val r = SavedReceipt(d.date, false, DayReceipt.build(d, o, number(saved, d.date, false), word))
        save(v, r)
        return r
    }
}
