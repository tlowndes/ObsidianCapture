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
            val due = DUE.find(line)?.groupValues?.get(1)?.let(LocalDate::parse) ?: return null
            val since = SINCE.find(line)?.groupValues?.get(1)?.let(LocalDate::parse) ?: return null
            return since to due
        }

        /** Pushes the due date out by [weeks], as "Give them longer" does (two weeks). */
        fun extend(line: String, weeks: Long = 2): String {
            val due = DUE.find(line)?.groupValues?.get(1)?.let(LocalDate::parse) ?: return line
            return line.replace(DUE, "📅 ${due.plusWeeks(weeks)}")
        }
    }
}
