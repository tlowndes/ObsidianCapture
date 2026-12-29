package uk.tomlowndes.capture

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random

/** One side quest from the quests note, with the heading it sits under ("Look", "Make", "Mine"). */
data class Quest(val text: String, val kind: String)

/** PICKED is chosen but not on paper yet, so it can still be swapped. */
enum class QuestState { PICKED, PRINTED, DONE }

/** One day's quest. [doneAt] is set when [state] is DONE. */
data class QuestDay(val date: LocalDate, val text: String, val state: QuestState = QuestState.PICKED, val doneAt: LocalDateTime? = null)

/**
 * Receipt Quest (receipt-quest-v1): one small side quest a day on the pocket printer. The quests live in one note
 * and the log in another. A day has one quest, so its date is its id and the QR on the slip is `flightdeck://quest/<date>`.
 * Log lines are plain bullets, never `- [ ]`, so a quest never turns up as a task.
 */
object ReceiptQuest {
    const val LIST = "${FlightNotes.DIR}/Receipt quests.md"
    const val LOG = "${FlightNotes.DIR}/Receipt quest log.md"
    const val MINE = "Mine"
    private const val LINK = "${TicketRail.SCHEME}://quest/"
    /** A quest doesn't come round again for this many days, when the list is long enough. */
    private const val REST = 30

    val STARTER = """
        # Receipt quests

        One quest per line, under any heading you like. Flight Deck picks one a day.

        ## Look
        - Photograph something older than you
        - Find a typeface you've never noticed on your street
        - Spot five things the exact same colour
        - Find a face in something that isn't a face
        - Photograph the best shadow you can find
        - Look up. Photograph something above head height
        - Find a hand-painted sign
        - Count every shade of green you can see from one spot
        - Find something repaired, and work out how

        ## Make
        - Draw your breakfast in under a minute
        - Redesign one road sign on a sticky note
        - Make a tiny poster for today
        - Draw your left hand with your other hand
        - Write a six-word story about this morning
        - Design a logo for your kettle
        - Make a paper plane and beat your first throw
        - Draw the view from memory, then check it
        - Turn a scribble into an animal

        ## Go
        - Walk a street you've never walked down
        - Take the longer way back
        - Sit somewhere outside for ten minutes with no phone
        - Go into a shop you always walk past
        - Follow a sound until you find what's making it
        - Find the nearest tree you can't name, and name it

        ## Say
        - Tell someone a thing they did well
        - Text a friend a photo of the two of you
        - Ask someone what they'd do with a free Tuesday
        - Learn how to say thank you in a new language
        - Ask someone older for their best bit of advice
        - Recommend one song to one person, and say why

        ## Taste and hear
        - Eat something you haven't had for a year
        - Listen to one album from the year you were born
        - Make a sandwich worth naming, and name it
        - Listen to a whole song with your eyes shut
        - Put on a record you'd forgotten about

        ## Sort
        - Fix one thing that's been annoying you for weeks
        - Bin five things from one drawer
        - Delete ten photos and print one
        - Put something back where it actually belongs
    """.trimIndent() + "\n"

    const val LOG_HEADER = "# Receipt quest log\n\n"

    private val ITEM = Regex("^\\s*[-*]\\s+(?!\\[.])(.+?)\\s*$")
    private val HM = DateTimeFormatter.ofPattern("HH:mm")
    private val LINE = Regex("^\\s*-\\s+(\\d{4}-\\d{2}-\\d{2})\\s*·\\s*(.+?)\\s*·\\s*(picked|printed|done (?:(\\d{4}-\\d{2}-\\d{2}) )?(\\d{2}:\\d{2}))\\s*$")

    // ---- the quests ----

    fun quests(text: String): List<Quest> {
        var kind = MINE
        val out = mutableListOf<Quest>()
        Md.stripGenerated(text).split("\n").forEach { raw ->
            val line = raw.trimEnd('\r')
            if (line.startsWith("## ")) { kind = line.removePrefix("## ").trim(); return@forEach }
            ITEM.matchEntire(line)?.let { out += Quest(Md.plainWiki(it.groupValues[1]), kind) }
        }
        return out.distinctBy { it.text.lowercase(Locale.UK) }
    }

    /** Adds [text] at the end of the Mine section, making it if needed. False when it's blank or already there. */
    fun addTo(lines: MutableList<String>, text: String): Boolean {
        val t = clean(text)
        if (t.isEmpty() || quests(lines.joinToString("\n")).any { it.text.equals(t, ignoreCase = true) }) return false
        val generated = lines.indexOfFirst { it.contains("auto-backlinks:start") || it.trim().equals("## Related", true) }
        val end = if (generated >= 0) generated else lines.size
        val head = (0 until end).firstOrNull { lines[it].trim().equals("## $MINE", ignoreCase = true) }
        var at = head?.let { h -> (h + 1 until end).firstOrNull { lines[it].startsWith("## ") } ?: end } ?: end
        while (at > (head?.plus(1) ?: 0) && lines[at - 1].isBlank()) at--
        lines.addAll(at, if (head != null) listOf("- $t") else listOf("", "## $MINE", "- $t"))
        return true
    }

    private fun clean(s: String) = s.replace(Regex("\\s+"), " ").trim().removePrefix("- ").trim()

    // ---- the log ----

    fun line(d: QuestDay): String = "- ${d.date} · ${d.text} · " + when (d.state) {
        QuestState.PICKED -> "picked"
        QuestState.PRINTED -> "printed"
        // The day is only written when it was done later than the day it was for.
        QuestState.DONE -> "done " + d.doneAt!!.let { (if (it.toLocalDate() == d.date) "" else "${it.toLocalDate()} ") + it.format(HM) }
    }

    /** Every logged day, oldest first. */
    fun log(text: String): List<QuestDay> = text.split("\n").mapNotNull { l ->
        val m = LINE.matchEntire(l.trimEnd('\r')) ?: return@mapNotNull null
        runCatching {
            val date = LocalDate.parse(m.groupValues[1])
            val word = m.groupValues[3]
            val state = when (word) { "picked" -> QuestState.PICKED; "printed" -> QuestState.PRINTED; else -> QuestState.DONE }
            val at = if (state != QuestState.DONE) null else
                LocalDateTime.of(m.groupValues[4].ifEmpty { null }?.let(LocalDate::parse) ?: date, java.time.LocalTime.parse(m.groupValues[5]))
            QuestDay(date, m.groupValues[2], state, at)
        }.getOrNull()
    }.distinctBy { it.date }.sortedBy { it.date }

    /** Puts [d] in the log: over that day's line, or on the end. */
    fun put(lines: MutableList<String>, d: QuestDay) {
        val i = lines.indexOfFirst { LINE.matchEntire(it.trimEnd('\r'))?.groupValues?.get(1) == d.date.toString() }
        if (i >= 0) { lines[i] = line(d); return }
        while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.lastIndex)
        if (lines.isNotEmpty() && lines.last().startsWith("#")) lines.add("")
        lines.add(line(d))
    }

    /** "No. 12": the slip's number, counting the days logged before it. */
    fun number(log: List<QuestDay>, date: LocalDate): Int = log.count { it.date.isBefore(date) } + 1

    fun doneCount(log: List<QuestDay>): Int = log.count { it.state == QuestState.DONE }

    // ---- picking ----

    /**
     * The quest for [date]: the same one all day, and none from the last [REST] days while the list is long enough.
     * [not] is one being swapped away.
     */
    fun pick(quests: List<Quest>, log: List<QuestDay>, date: LocalDate, not: String? = null, rnd: Random = Random(date.toEpochDay())): Quest? {
        val others = quests.filter { !it.text.equals(not, ignoreCase = true) }.ifEmpty { quests }
        if (others.isEmpty()) return null
        val recent = log.filter { it.date.isBefore(date) }.takeLast(minOf(REST, others.size - 1)).map { it.text.lowercase(Locale.UK) }.toSet()
        return others.filter { it.text.lowercase(Locale.UK) !in recent }.ifEmpty { others }.random(rnd)
    }

    // ---- the QR ----

    fun link(date: LocalDate) = LINK + date

    /** The day in a scanned code or opened link, or null when it isn't a quest's. */
    fun parseLink(s: String): LocalDate? {
        val t = s.trim()
        if (!t.startsWith(LINK, ignoreCase = true)) return null
        return runCatching { LocalDate.parse(t.substring(LINK.length).trim('/')) }.getOrNull()
    }

    // ---- vault ----

    private fun ensure(v: Vault, path: String, text: String) {
        if (v.entry(path) != null) return
        v.mkdirs(FlightNotes.DIR)
        VaultIo.write(v, v.create(FlightNotes.DIR, nameOf(path).removeSuffix(".md"), "md"), text)
    }

    fun loadQuests(v: Vault): List<Quest> { ensure(v, LIST, STARTER); return quests(VaultIo.read(v, LIST)) }

    fun loadLog(v: Vault): List<QuestDay> = log(v.read(LOG).orEmpty())

    /** [date]'s quest: the logged one, or the pick that would be logged. Null when the quests note is empty. */
    fun forDay(v: Vault, date: LocalDate): QuestDay? {
        val log = loadLog(v)
        return log.firstOrNull { it.date == date } ?: pick(loadQuests(v), log, date)?.let { QuestDay(date, it.text) }
    }

    fun save(v: Vault, d: QuestDay) {
        ensure(v, LOG, LOG_HEADER)
        VaultIo.edit(v, LOG) { put(it, d) }
    }

    /** Another quest for [date]. One already on paper stays, so the slip and the log never disagree. */
    fun swap(v: Vault, date: LocalDate, rnd: Random = Random.Default): QuestDay? {
        val now = forDay(v, date) ?: return null
        if (now.state != QuestState.PICKED) return now
        val next = pick(loadQuests(v), loadLog(v), date, not = now.text, rnd = rnd) ?: return now
        return QuestDay(date, next.text).also { save(v, it) }
    }

    /** Logs [d] as printed. One already done stays done (a reprint). */
    fun printed(v: Vault, d: QuestDay) {
        if (loadLog(v).firstOrNull { it.date == d.date }?.state == QuestState.DONE) return
        save(v, d.copy(state = QuestState.PRINTED, doneAt = null))
    }

    /**
     * Marks [date]'s quest done. Returns the day as it was before and as it is now (the same when it was already done),
     * or null when nothing was logged for that day. Today's counts even if it was never printed.
     */
    fun done(v: Vault, date: LocalDate, at: LocalDateTime = LocalDateTime.now()): Pair<QuestDay, QuestDay>? {
        val before = loadLog(v).firstOrNull { it.date == date } ?: (if (date == at.toLocalDate()) forDay(v, date) else null) ?: return null
        if (before.state == QuestState.DONE) return before to before
        val after = before.copy(state = QuestState.DONE, doneAt = at.withSecond(0).withNano(0))
        save(v, after)
        return before to after
    }

    fun add(v: Vault, text: String): Boolean {
        ensure(v, LIST, STARTER)
        var added = false
        VaultIo.edit(v, LIST) { added = addTo(it, text) }
        return added
    }
}
