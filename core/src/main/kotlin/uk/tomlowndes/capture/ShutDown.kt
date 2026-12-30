package uk.tomlowndes.capture

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The steps of Shut down. It always starts with what's left; tomorrow is the last one that changes anything. */
enum class ShutStep { LEFT, CHECK_IN, WEEK, TOMORROW, RECEIPT }

/** Where one leftover goes: a day, no date at all, or dropped. */
data class ShutMove(val to: LocalDate?, val drop: Boolean = false)

/** Shut down (daily-flow-v2): one tap moves everything left, then the check-in, then tomorrow. */
object ShutDown {
    private val DAY = DateTimeFormatter.ofPattern("EEE d", Locale.UK)

    /**
     * The check-in is left out once it's written, and the week's review is a step on Sundays. The Day Receipt comes
     * after tomorrow when [receipt] is on.
     */
    fun steps(today: LocalDate, checkedIn: Boolean, receipt: Boolean = false): List<ShutStep> = listOfNotNull(
        ShutStep.LEFT, ShutStep.CHECK_IN.takeIf { !checkedIn },
        ShutStep.WEEK.takeIf { today.dayOfWeek == DayOfWeek.SUNDAY }, ShutStep.TOMORROW, ShutStep.RECEIPT.takeIf { receipt },
    )

    /** Today's open tasks. Late ones are [DayQueue.slipped] and have their own line. */
    fun left(tasks: List<TaskItem>, today: LocalDate): List<TaskItem> =
        tasks.filter { it.due == today }.sortedWith(TaskViews.byPriority)

    /** The days offered for one task: tomorrow and the five after it. A date further off is picked on the calendar. */
    fun days(today: LocalDate): List<LocalDate> = (1L..6L).map { today.plusDays(it) }

    /** "Tomorrow", "Mon 4", "No date" or "Drop". */
    fun word(m: ShutMove, today: LocalDate): String = when {
        m.drop -> "Drop"
        m.to == null -> "No date"
        m.to == today.plusDays(1) -> "Tomorrow"
        else -> m.to.format(DAY)
    }

    fun question(left: Int): String = when (left) {
        0 -> "Nothing left for today"
        1 -> "1 left. Move it?"
        else -> "$left left. Move them all?"
    }

    /** The button under the list. [moving] and [dropping] are how many of each. */
    fun button(moving: Int, dropping: Int): String = when {
        moving + dropping == 0 -> "Carry on"
        moving == 0 -> if (dropping == 1) "Drop it and carry on" else "Drop them and carry on"
        moving + dropping == 1 -> "Move it and carry on"
        else -> "Move them and carry on"
    }

    /** Tomorrow's weather in a few words: "4°, dry" or "4°, rain likely". Null when there's no forecast. */
    fun sky(trip: Trip): String? = trip.low?.let { "$it°, " + if (trip.rainChance >= LaunchPad.RAIN_AT) "rain likely" else "dry" }

    /** What tomorrow starts with: tonight's pick if there is one, else the first task due that day. */
    fun firstPick(tasks: List<TaskItem>, picked: List<String>, tomorrow: LocalDate): TaskItem? =
        DayQueue.today(tasks, picked, tomorrow).firstOrNull()
}
