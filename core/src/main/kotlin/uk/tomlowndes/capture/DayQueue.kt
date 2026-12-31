package uk.tomlowndes.capture

import java.time.LocalDate

/**
 * What the Deck puts in front of you (daily-flow-v2): [now] is the first thing you picked that's still open, [then]
 * is what follows, and [slipped] is how many late tasks are waiting to be sorted. Late tasks never jump the queue.
 */
data class DayQueue(
    val now: TaskItem?, val then: List<TaskItem>, val slipped: Int,
    /** Where [now] sits in today's picks, from 1, and how many picks there are; 0 when it wasn't a pick. */
    val place: Int = 0, val picks: Int = 0,
    /** Today's tasks set aside with Not now. */
    val aside: Int = 0,
) {
    /** "1 OF 2" for a pick, else null. */
    val placeLabel get() = if (place > 0 && picks > 1) "$place of $picks" else null

    companion object {
        /**
         * How a pick is remembered: its words, so giving it a date, an estimate or a ticket id doesn't lose it.
         * The same words in two notes count as one pick; the first open one is used.
         */
        fun key(t: TaskItem): String = TaskViews.plainText(t).lowercase()

        /** Today's open tasks in the order to do them: your picks first, then anything else due today, flagged first. */
        fun today(tasks: List<TaskItem>, picks: List<String>, today: LocalDate): List<TaskItem> {
            val due = tasks.filter { it.due == today }
            val picked = picks.mapNotNull { k -> due.firstOrNull { key(it) == k } }.distinct()
            return picked + due.filter { it !in picked }.sortedWith(TaskViews.byPriority)
        }

        /** Late tasks waiting to be sorted. */
        fun slipped(tasks: List<TaskItem>, today: LocalDate): List<TaskItem> =
            tasks.filter { it.due != null && it.due.isBefore(today) }.sortedBy { it.due }

        /**
         * [skipped] holds raw lines set aside with Not now. [maxMinutes] is a low-energy day: short tasks come first,
         * but nothing you picked is hidden.
         */
        fun of(
            tasks: List<TaskItem>, picks: List<String>, today: LocalDate,
            skipped: Set<String> = emptySet(), maxMinutes: Int? = null,
        ): DayQueue {
            val all = today(tasks, picks, today)
            val open = all.filter { it.raw !in skipped }
            // Lent Out: loans are never Now, and a low-energy day doesn't hide them. They follow the rest of today.
            val loans = open.filter { Loan.isLoanLine(it.raw) }
            val work = open - loans.toSet()
            val ordered = if (maxMinutes == null) work
            else work.filter { (Deck.minutes(it) ?: Int.MAX_VALUE) <= maxMinutes }.let { short -> short + work.filter { it !in short } }
            val now = ordered.firstOrNull()
            val order = ordered + loans
            // A pick moved to another day is no longer one of today's; one that's gone from the list was done.
            val moved = tasks.filter { it.due != today }.map { key(it) }.toSet() - all.map { key(it) }.toSet()
            val mine = picks.distinct().filter { it !in moved }
            return DayQueue(
                now = now, then = (ordered.drop(1) + loans), slipped = slipped(tasks, today).size,
                place = now?.let { mine.indexOf(key(it)) + 1 } ?: 0, picks = mine.size, aside = all.size - open.size,
            )
        }

        /** What the Deck's "What matters today?" card offers: due today, then late, then this week, then undated. */
        fun choices(tasks: List<TaskItem>, today: LocalDate, max: Int = 8): List<TaskItem> {
            val (due, rest) = DayPlan.candidates(tasks, today, Int.MAX_VALUE).partition { it.due == today }
            return (due.sortedWith(TaskViews.byPriority) + rest).take(max)
        }

        /** The next thing for the widget and Heads Up: today's queue, or the old next step when today is empty. */
        fun next(tasks: List<TaskItem>, picks: List<String>, today: LocalDate, skipped: Set<String> = emptySet()): TaskItem? =
            of(tasks, picks, today, skipped).now ?: Deck.nextStep(tasks, skipped)
    }
}
