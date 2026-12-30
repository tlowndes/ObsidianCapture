package uk.tomlowndes.capture

import java.time.LocalDate

/** The shareable weekly recap (build-queue O4). [perDay] is tasks ticked each of the 7 days ending [to]. */
data class Recap(
    val from: LocalDate, val to: LocalDate, val tasksDone: Int, val focusMin: Int, val bestStreak: Int,
    val jobsApplied: Int, val habitsHit: Int, val perDay: List<Pair<LocalDate, Int>>, val mood: String?,
) {
    val best get() = perDay.maxByOrNull { it.second }?.takeIf { it.second > 0 }
}

/** Monday to [to]: the weekly receipt's numbers, counted the same way as the review's. */
data class WeekTotals(
    val from: LocalDate, val to: LocalDate, val perDay: List<Pair<LocalDate, Int>>, val quests: Int, val focusMin: Int,
    val drinks: List<Poured>,
) {
    val tasksDone get() = perDay.sumOf { it.second }
}

object Recaps {
    fun perDay(done: List<DoneTask>, days: List<LocalDate>) = days.map { d -> d to done.count { it.done == d } }

    fun focusMinutes(focus: List<FocusSession>, from: LocalDate, to: LocalDate) =
        focus.filter { !it.at.toLocalDate().isBefore(from) && !it.at.toLocalDate().isAfter(to) }.sumOf { it.minutes }

    /** The week holding [today], from Monday up to [today]. On a Sunday it's the same seven days [build] covers. */
    fun week(done: List<DoneTask>, focus: List<FocusSession>, quests: List<QuestDay>, habits: HabitsNote, today: LocalDate): WeekTotals {
        val from = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
        val days = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.toList()
        val drinks = habits.drinks.drinks.mapNotNull { d ->
            val n = days.sumOf { Drinks.count(habits, d, it) }
            val ml = days.sumOf { habits.day(it).waterMl }
            if (n <= 0) null else Poured(d.name, n, if (d.water) "${Habits.litres(ml)} L" else null)
        }
        val finished = quests.count { q -> q.state == QuestState.DONE && q.doneAt?.toLocalDate() in days }
        return WeekTotals(from, today, perDay(done, days), finished, focusMinutes(focus, from, today), drinks)
    }

    fun build(
        done: List<DoneTask>, focus: List<FocusSession>, habits: HabitsNote?, jobs: List<Job>, today: LocalDate,
    ): Recap {
        val from = today.minusDays(6)
        val days = (0L..6L).map { from.plusDays(it) }
        val perDay = perDay(done, days)
        val focusMin = focusMinutes(focus, from, today)
        val hit = habits?.let { n ->
            val pairs = days.filter { !it.isAfter(today) }.map { n.progress(it) }
            val total = pairs.sumOf { it.second }
            if (total == 0) 0 else pairs.sumOf { it.first } * 100 / total
        } ?: 0
        val streak = habits?.let { n -> n.active.maxOfOrNull { n.streak(it, today) } } ?: 0
        val applied = jobs.count { j -> j.applied?.let { !it.isBefore(from) && !it.isAfter(today) } == true }
        val mood = habits?.let { Mood.insight(it, days, perDay.toMap()) }
        return Recap(from, today, done.size, focusMin, streak, applied, hit, perDay, mood)
    }

    /** "4h 10m", "45m". */
    fun hours(min: Int) = if (min < 60) "${min}m" else if (min % 60 == 0) "${min / 60}h" else "${min / 60}h ${min % 60}m"

    /** "Best day: Thursday, 7 tasks." */
    fun bestLine(r: Recap): String? = r.best?.let { (d, n) ->
        "Best day: ${d.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.UK)}, $n ${if (n == 1) "task" else "tasks"}."
    }

    /** The lines Save to vault writes into the week's recap note. */
    fun note(r: Recap): String = buildString {
        val week = r.to.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR)
        append("# Week $week recap\n\n")
        append("${r.from} to ${r.to}\n\n")
        append("- Tasks done: ${r.tasksDone}\n")
        append("- Focus: ${hours(r.focusMin)}\n")
        append("- Best streak: ${r.bestStreak} days\n")
        append("- Jobs applied: ${r.jobsApplied}\n")
        append("- Habits hit: ${r.habitsHit}%\n")
        bestLine(r)?.let { append("\n$it\n") }
        r.mood?.let { append("\n$it\n") }
        append("\n| Day | Tasks |\n|---|---|\n")
        r.perDay.forEach { (d, n) -> append("| ${d.dayOfWeek.name.take(3).lowercase().replaceFirstChar { it.uppercase() }} ${d.dayOfMonth} | $n |\n") }
    }

    fun noteName(r: Recap) = "Week ${r.to.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR)} recap"
}
