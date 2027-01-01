package uk.tomlowndes.capture

import java.time.LocalDate

/**
 * Lent Out: a loan is a task with a person and a date. "lent drill to Sam" becomes
 * `- [ ] #task #lent Drill to Sam 📅 2027-01-31 (lent 2026-12-31)`, so it shows in Tasks on the day.
 * Plain text, so Obsidian and the Windows app need nothing extra.
 */
data class Loan(val kind: Kind, val item: String, val person: String, val lentOn: LocalDate, val due: LocalDate) {
    enum class Kind(val tag: String) { LENT("#lent"), BORROWED("#borrowed") }

    /** The text after `#task` and before the due date, as Quick Task.md takes it. */
    fun taskText(): String =
        "${kind.tag} ${item.replaceFirstChar { it.uppercaseChar() }} ${if (kind == Kind.LENT) "to" else "from"} $person (${if (kind == Kind.LENT) "lent" else "borrowed"} $lentOn)"

    /** The task line, as written to ⚡ Quick Task.md. */
    fun toLine(): String =
        "- [ ] #task ${kind.tag} ${item.replaceFirstChar { it.uppercaseChar() }} ${if (kind == Kind.LENT) "to" else "from"} $person 📅 $due (${if (kind == Kind.LENT) "lent" else "borrowed"} $lentOn)"

    companion object {
        /** How long before it asks, in months. Tom chose one month. */
        const val DEFAULT_MONTHS = 1L

        private val CAPTURE = Regex("""^\s*(lent|borrowed)\s+(.+?)\s+(to|from)\s+(.+?)\s*$""", RegexOption.IGNORE_CASE)
        private val LINE = Regex("""#(lent|borrowed)\b""")
        private val DUE = Regex("""📅\s*(\d{4}-\d{2}-\d{2})""")
        private val SINCE = Regex("""\((?:lent|borrowed) (\d{4}-\d{2}-\d{2})\)""")
        /** The "(lent 2026-12-31)" stamp, hidden from task titles. */
        val STAMP = Regex("""\s*\((?:lent|borrowed) \d{4}-\d{2}-\d{2}\)""")

        /** Reads a Quick Capture line such as "lent drill to Sam". Null when it doesn't fit, so it's saved as an ordinary task. */
        fun parse(text: String, today: LocalDate, months: Long = DEFAULT_MONTHS): Loan? {
            val m = CAPTURE.matchEntire(text) ?: return null
            val verb = m.groupValues[1].lowercase()
            val prep = m.groupValues[3].lowercase()
            // "lent … to …" and "borrowed … from …" only; anything else is ambiguous.
            if ((verb == "lent") != (prep == "to")) return null
            val item = m.groupValues[2].trim()
            val person = m.groupValues[4].trim()
            if (item.isEmpty() || person.isEmpty()) return null
            val kind = if (verb == "lent") Kind.LENT else Kind.BORROWED
            return Loan(kind, item, person, today, today.plusMonths(months))
        }

        /** Whether a task line is a loan (has #lent or #borrowed). */
        fun isLoanLine(line: String): Boolean = LINE.containsMatchIn(line)

        /** The due date and the day it was lent, read from a saved loan line. Null when either is missing. */
        fun dates(line: String): Pair<LocalDate, LocalDate>? {
            val due = DUE.find(line)?.groupValues?.get(1)?.let(::date) ?: return null
            return (since(line) ?: return null) to due
        }

        private fun date(s: String) = runCatching { LocalDate.parse(s) }.getOrNull()

        /** The day it was lent or borrowed, from its stamp. */
        private fun since(line: String): LocalDate? = SINCE.find(line)?.groupValues?.get(1)?.let(::date)

        /** Pushes the due date out by [weeks], as "Give them longer" does (two weeks). */
        fun extend(line: String, weeks: Long = 2): String {
            val due = DUE.find(line)?.groupValues?.get(1)?.let(LocalDate::parse) ?: return line
            return line.replace(DUE, "📅 ${due.plusWeeks(weeks)}")
        }

    private val ASK = Regex("""(?i)\bwho['’]?s got\b|^\s*(lent|borrowed|loans?)\s*$""")
    /** The last "to" or "from" is the one before the person, so "Guide to Rome to Sam" is with Sam. */
    private val WHO = Regex("""#(lent|borrowed)\s+(.+)\s+(?:to|from)\s+(.+?)\s*(?:\(|📅|$)""")

    /** True when a search asks about loans: "who's got", "lent", "borrowed", "loans". */
    fun isAsk(query: String): Boolean = ASK.containsMatchIn(query.trim())

    /**
     * Open loans from [tasks] for a search: all of them when [query] asks about loans, otherwise those whose text
     * has every word typed. Soonest due first.
     */
    fun matching(tasks: List<TaskItem>, query: String): List<TaskItem> {
        val loans = tasks.filter { isLoanLine(it.raw) }
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val hits = if (isAsk(query) || words.isEmpty()) loans
            else loans.filter { t -> words.all { it in t.raw.lowercase() } }
        return hits.sortedBy { it.due ?: LocalDate.MAX }
    }

    /** Every open loan in [tasks], soonest back first; one without a date goes last (lent-out-tile-v1). */
    fun open(tasks: List<TaskItem>): List<OpenLoan> = matching(tasks, "").map { t ->
        val m = WHO.find(t.raw)
        val lent = LINE.find(t.raw)!!.groupValues[1] == "lent"
        OpenLoan(t, lent, m?.groupValues?.get(2)?.trim()?.replaceFirstChar { it.uppercaseChar() } ?: TaskViews.plainText(t), m?.groupValues?.get(3)?.trim(), since(t.raw))
    }

    /** "2 lent · 1 borrowed", or "Nothing out". */
    fun totals(loans: List<OpenLoan>): String {
        val lent = loans.count { it.lent }
        return listOfNotNull("$lent lent".takeIf { lent > 0 }, "${loans.size - lent} borrowed".takeIf { loans.size > lent }).joinToString(" · ").ifEmpty { "Nothing out" }
    }

    /** What the tile says: how many are due, else how many are out, else how many are borrowed. */
    fun tile(loans: List<OpenLoan>, today: LocalDate): String {
        val due = loans.count { it.isDue(today) }
        val lent = loans.count { it.lent }
        return when { due > 0 -> "$due due"; lent > 0 -> "$lent out"; loans.isNotEmpty() -> "${loans.size} borrowed"; else -> "Nothing out" }
    }

    /** "Give them longer": two more weeks, counted from today when it's already late, so it never lands in the past. */
    fun longer(due: LocalDate?, today: LocalDate): LocalDate = maxOf(due ?: today, today).plusWeeks(2)

    /** "31 January". */
    fun day(d: LocalDate) = "${d.dayOfMonth} ${d.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.UK)}"

    /** "Lent since 31 December · back by 31 January" or "Borrowed 2 December · give back 2 January". Null if the line isn't a loan. */
    fun subline(raw: String): String? {
        val (since, due) = dates(raw) ?: return null
        return if (raw.contains("#lent")) "Lent since ${day(since)} · back by ${day(due)}"
        else "Borrowed ${day(since)} · give back ${day(due)}"
    }

    /** "Drill, with Sam since 31 December" for a saved loan line. Null if the line isn't one. */
    fun describe(raw: String): String? {
        val m = WHO.find(raw) ?: return null
        val lent = m.groupValues[1] == "lent"
        val item = m.groupValues[2].trim().replaceFirstChar { it.uppercaseChar() }
        val person = m.groupValues[3].trim()
        val since = dates(raw)?.first?.let { " since ${it.dayOfMonth} ${it.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.UK)}" }.orEmpty()
        return "$item, ${if (lent) "with" else "from"} $person$since"
    }
    }
}

/** One open loan as Lent Out shows it: [task] is the line in Quick Task, which is all there is of it. */
data class OpenLoan(val task: TaskItem, val lent: Boolean, val item: String, val person: String?, val since: LocalDate?) {
    /** "Tent, with Dave" or "Ladder, from Mum". */
    val title: String get() = if (person == null) item else "$item, ${if (lent) "with" else "from"} $person"

    /** "Lent since 30 November" or "Borrowed 20 December". */
    val sub: String get() = since?.let { (if (lent) "Lent since " else "Borrowed ") + Loan.day(it) } ?: if (lent) "Lent" else "Borrowed"

    fun isDue(today: LocalDate) = task.due?.let { !it.isAfter(today) } == true

    /** When it's due back: "Back today", "3 days late", "Tomorrow", "31 January". */
    fun whenWord(today: LocalDate): String {
        val due = task.due ?: return "No date"
        val days = java.time.temporal.ChronoUnit.DAYS.between(today, due)
        return when { days == 0L -> "Back today"; days == 1L -> "Tomorrow"; days == -1L -> "1 day late"; days < 0 -> "${-days} days late"; else -> Loan.day(due) }
    }
}
