package uk.tomlowndes.capture

import java.math.BigDecimal
import java.time.LocalDate

/** The groups the Flight Deck Tasks tab shows, in order. Later also holds undated tasks. */
enum class TaskGroup(val title: String) { OVERDUE("Overdue"), TODAY("Today"), WEEK("This week"), LATER("Later"), IDEAS("Ideas") }

/** Filters on the Tasks tab, beyond tags. */
enum class TaskFilter { WORK, PERSONAL, SHORT, URGENT }

/** How the Tasks tab orders its list: due-date groups (flagged first in each) or priority groups. */
enum class TaskSort { DUE, PRIORITY }

object TaskViews {
    private val TAG = Regex("(?:^|\\s)(#(?!task\\b)[\\w/-]+)")
    /** Tags that put a task on the work side (amber edge); everything else is personal. */
    val WORK_TAGS = setOf("#work", "#jobs")
    const val SHORT_MIN = 15

    fun tags(t: TaskItem): List<String> = TAG.findAll(t.raw).map { it.groupValues[1].lowercase() }.distinct().toList()

    fun isWork(t: TaskItem) = tags(t).any { it in WORK_TAGS }

    /** Task text without its tags, for showing next to a tag chip. */
    fun plainText(t: TaskItem) = t.text.replace(TAG, "").replace(Loan.STAMP, "").replace(Regex("\\s+"), " ").trim().ifBlank { t.text }

    /** Tags used across [tasks], most used first, for the filter chips. */
    fun topTags(tasks: List<TaskItem>, max: Int = 6): List<String> =
        tasks.flatMap { tags(it) }.groupingBy { it }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(max).map { it.key }

    fun matches(t: TaskItem, tag: String?, filter: TaskFilter?, query: String = ""): Boolean {
        if (tag != null && tag !in tags(t)) return false
        when (filter) {
            TaskFilter.WORK -> if (!isWork(t)) return false
            TaskFilter.PERSONAL -> if (isWork(t)) return false
            TaskFilter.SHORT -> if ((Deck.minutes(t) ?: Int.MAX_VALUE) > SHORT_MIN) return false
            TaskFilter.URGENT -> if (!Priority.of(t).urgent) return false
            null -> {}
        }
        return query.isBlank() || t.text.contains(query.trim(), ignoreCase = true)
    }

    fun groupOf(d: LocalDate?, today: LocalDate): TaskGroup = when (TaskGroups.bucketOf(d, today)) {
        Bucket.OVERDUE -> TaskGroup.OVERDUE
        Bucket.TODAY -> TaskGroup.TODAY
        Bucket.TOMORROW, Bucket.WEEK -> TaskGroup.WEEK
        Bucket.LATER, Bucket.NONE -> TaskGroup.LATER
    }

    /** The group a task goes in: an #idea with no date sits in Ideas (capture-compact-v3) so it doesn't clutter Later. */
    fun groupFor(t: TaskItem, today: LocalDate): TaskGroup =
        if (t.due == null && IDEA_TAG in tags(t)) TaskGroup.IDEAS else groupOf(t.due, today)

    const val IDEA_TAG = "#idea"
    const val EXPLORE_TAG = "#explore"

    /** "!" for an idea, "?" for an explore (the bullet journal marks), else null. */
    fun kindMark(t: TaskItem): String? = tags(t).let { when { IDEA_TAG in it -> "!"; EXPLORE_TAG in it -> "?"; else -> null } }

    /** Flagged tasks first (highest first, low and lowest after unflagged ones), then by due date, undated last. */
    val byPriority: Comparator<TaskItem> = compareBy<TaskItem> { Priority.of(it).level }.thenBy { it.due ?: LocalDate.MAX }

    /** Non-empty groups in order, each with flagged tasks first, then by due date with undated tasks last. */
    fun groups(tasks: List<TaskItem>, today: LocalDate): List<Pair<TaskGroup, List<TaskItem>>> =
        TaskGroup.values().mapNotNull { g ->
            tasks.filter { groupFor(it, today) == g }.sortedWith(byPriority)
                .takeIf { it.isNotEmpty() }?.let { g to it }
        }

    /** Non-empty priority groups (Highest … No priority … Lowest), each by due date with undated tasks last. */
    fun priorityGroups(tasks: List<TaskItem>): List<Pair<Priority, List<TaskItem>>> =
        Priority.values().sortedBy { it.level }.mapNotNull { p ->
            tasks.filter { Priority.of(it) == p }.sortedBy { it.due ?: LocalDate.MAX }
                .takeIf { it.isNotEmpty() }?.let { p to it }
        }

    /**
     * The [max] most recently ticked of [done]. [stamps] holds the moment the app ticked a line (done line ->
     * epoch millis); other lines count from the start of their ✅ day. Ties keep [done]'s order.
     */
    fun recentDone(done: List<TickedTask>, stamps: Map<String, Long>, max: Int = 5): List<TickedTask> =
        done.sortedByDescending { d ->
            stamps[d.raw] ?: d.done?.atStartOfDay(java.time.ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: Long.MIN_VALUE
        }.take(max)

    /** "£163" or "£12.50". */
    fun money(v: BigDecimal): String = "£" + v.stripTrailingZeros().let { if (it.scale() <= 0) it.toPlainString() else v.setScale(2).toPlainString() }
}
