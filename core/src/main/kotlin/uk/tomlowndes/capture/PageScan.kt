package uk.tomlowndes.capture

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What a line on a scanned notebook page becomes (paper-planner-v1). */
enum class ScanKind(val mark: String, val label: String, val goes: String) {
    TASK("•", "New task", "Quick Task"),
    EVENT("○", "Event", "Events"),
    NOTE("–", "Note", "Inbox"),
    IDEA("★", "Idea", "Ideas"),
    DONE("×", "Marks done", "Tasks"),
}

/** One line read off the page. [unsure] are words the reader wasn't sure of, shown in amber for checking. */
data class ScanLine(val kind: ScanKind, val text: String, val time: LocalTime? = null, val unsure: List<String> = emptyList())

/** A read page: the day from its date box (null when there was none) and its lines, top to bottom. */
data class PageRead(val date: LocalDate?, val lines: List<ScanLine>)

/**
 * Reads a Traveler's Notebook day page (paper-planner-v1, see [NotebookGuide]) with Claude, and works out where each
 * line goes: • tasks to Quick Task, ○ events to Events.md, – notes to the inbox, ★ ideas as #idea tasks, and × marks
 * tick off a task that's already in the app. Lines already in the vault are flagged so a second scan adds nothing twice.
 */
object PageScan {
    private val DAY = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.UK)

    fun system(today: LocalDate): String = """
        You read photos of Tom's handwritten Traveler's Notebook day page and turn them into lines for his to-do app. Today is ${today.format(DAY)}.
        The page has a date box at the top right (DD/MM), times down the left edge, tasks and events beside the times, and notes along the bottom.
        Each line starts with a mark: • task, ○ event, – note, ★ idea. A × through a mark, or a line struck through, means done.
        Reply with JSON only, no prose and no code fences:
        {"date_box": "DD/MM" or null, "lines": [{"kind": "task"|"event"|"note"|"idea"|"done", "text": string, "time": "HH:MM" or null, "unsure": [string]}]}
        - Lines top to bottom. Skip the printed-style labels (DATE, TIME, NOTES), the day name and the time numbers down the edge.
        - text: the words as written, without the mark, in UK English. Join a line that wraps onto the next.
        - time: for an event, the time written with it or the time it sits beside on the left edge; otherwise null.
        - done: a task with a × or struck through; text is the task's words.
        - A line with no clear mark: task if it reads like something to do, otherwise note.
        - unsure: any words in text you had to guess, copied exactly as they appear in text. Empty when sure.
    """.trimIndent()

    const val PROMPT = "Read this page."

    /** Claude's reply as a [PageRead], or null when it isn't the JSON asked for. */
    fun parse(reply: String, today: LocalDate): PageRead? {
        val raw = reply.trim()
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val o = runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrNull() ?: return null
        val arr = o.optJSONArray("lines") ?: return PageRead(dateBox(str(o, "date_box"), today), emptyList())
        val lines = (0 until arr.length()).mapNotNull { i ->
            val l = arr.optJSONObject(i) ?: return@mapNotNull null
            val text = str(l, "text") ?: return@mapNotNull null
            val kind = when (str(l, "kind")?.lowercase()) {
                "event" -> ScanKind.EVENT
                "note" -> ScanKind.NOTE
                "idea" -> ScanKind.IDEA
                "done" -> ScanKind.DONE
                else -> ScanKind.TASK
            }
            val unsure = l.optJSONArray("unsure")?.let { a -> (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() && text.contains(it) } }.orEmpty()
            ScanLine(kind, text, str(l, "time")?.let(::time), unsure)
        }
        return PageRead(dateBox(str(o, "date_box"), today), lines)
    }

    /**
     * "07/12" as a date near [today]: this year, or last year when that would be more than two months ahead
     * (a December page scanned in January). Null when it isn't a real day.
     */
    fun dateBox(box: String?, today: LocalDate): LocalDate? {
        val m = Regex("(\\d{1,2})\\s*[/.\\-]\\s*(\\d{1,2})").find(box ?: return null) ?: return null
        val (d, mo) = m.destructured
        val date = runCatching { LocalDate.of(today.year, mo.toInt(), d.toInt()) }.getOrNull() ?: return null
        return if (date.isAfter(today.plusMonths(2))) date.minusYears(1) else date
    }

    /** "14:00", "2pm", "9.30" as a time; null for anything else. */
    fun time(s: String): LocalTime? {
        val t = s.trim().lowercase(Locale.UK)
        Regex("^(\\d{1,2})[:.](\\d{2})$").matchEntire(t)?.let { val (h, m) = it.destructured; return runCatching { LocalTime.of(h.toInt(), m.toInt()) }.getOrNull() }
        Regex("^(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm)$").matchEntire(t)?.let {
            val (h, m, ap) = it.destructured
            val hour = h.toInt() % 12 + if (ap == "pm") 12 else 0
            return runCatching { LocalTime.of(hour, m.ifEmpty { "0" }.toInt()) }.getOrNull()
        }
        return null
    }

    /** Lines read on the phone without Claude (no key): the Bullet Journal reader, mapped to scan kinds. */
    fun fromRapidLog(entries: List<LogEntry>): List<ScanLine> = entries.map { e ->
        val kind = when (e.kind) {
            LogKind.EVENT -> ScanKind.EVENT
            LogKind.NOTE -> ScanKind.NOTE
            LogKind.IDEA -> ScanKind.IDEA
            else -> ScanKind.TASK
        }
        ScanLine(kind, e.text)
    }

    /** Lower case, marks and punctuation off, spaces squeezed: for matching what was written against what's saved. */
    fun norm(s: String): String = s.lowercase(Locale.UK)
        .replace(Regex("#\\S+|⏱\\s*\\d+m|[⏫🔼🔽📅⏳✅🔁]\\s*\\S*"), " ")
        .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    /** The open task a × line ticks off: same words, or one starting with the other (handwriting often shortens). */
    fun matchTask(text: String, open: List<TaskItem>): TaskItem? {
        val n = norm(text).takeIf { it.isNotEmpty() } ?: return null
        open.firstOrNull { norm(it.text) == n }?.let { return it }
        if (n.length < 4) return null
        return open.firstOrNull { val t = norm(it.text); t.length >= 4 && (t.startsWith(n) || n.startsWith(t)) }
    }

    /** True when [line] is already in the vault, so saving again would add it twice. */
    fun already(line: ScanLine, date: LocalDate, taskTexts: Collection<String>, events: List<AppEvent>, inbox: String): Boolean {
        val n = norm(line.text).takeIf { it.isNotEmpty() } ?: return false
        return when (line.kind) {
            ScanKind.TASK, ScanKind.IDEA -> taskTexts.any { norm(it) == n }
            ScanKind.EVENT -> events.any { it.date == date && norm(it.title) == n }
            ScanKind.NOTE -> inbox.lines().any { norm(it.removePrefix("-")) == n }
            ScanKind.DONE -> false
        }
    }

    /** The Quick Task line for a task or idea; ideas carry #idea so they show with the others. */
    fun taskText(line: ScanLine): String = if (line.kind == ScanKind.IDEA) RapidLog.withKindTag(line.text, LogKind.IDEA) else line.text

    fun event(line: ScanLine, date: LocalDate): AppEvent = AppEvent(date, line.text, line.time, if (line.time != null) AppEvents.DEFAULT_MINUTES else null)

    private fun str(o: JSONObject, k: String): String? = o.opt(k)?.takeIf { it != JSONObject.NULL }?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
}
