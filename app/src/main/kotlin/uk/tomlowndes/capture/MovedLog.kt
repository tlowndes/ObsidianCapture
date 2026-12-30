package uk.tomlowndes.capture

import android.content.Context
import java.time.LocalDate
import java.time.LocalDateTime

/** Which tasks were put off on which day, for the Day Receipt's VOID line. Kept on the phone only. */
internal object MovedLog {
    /** Notes that [t] went to [to]. Only tasks that were due (today or late) and have gone later count. */
    fun note(ctx: Context, t: TaskItem, to: LocalDate?) {
        val day = DayReceipt.dayOf(LocalDateTime.now())
        val due = t.due ?: return
        val prefs = AppPrefs(ctx)
        val key = TaskViews.plainText(t)
        // Moved back to that day or earlier: it wasn't put off after all.
        val others = prefs.movedLog.filterNot { it.startsWith("$day|") && it.substringAfter('|').substringAfter('|') == key }
        val kept = others.filter { it.substringBefore('|') >= day.minusDays(14).toString() }.toSet()
        prefs.movedLog = if (!due.isAfter(day) && (to == null || to.isAfter(day))) kept + "$day|$to|$key" else kept
    }

    /**
     * How many were put off on [day], and whether they all went to the next day. Only those still [open] and still
     * later count, so an Undo, a tick or a drop takes one off.
     */
    fun on(ctx: Context, day: LocalDate, open: List<TaskItem>): Pair<Int, Boolean> {
        val later = open.filter { it.due?.isAfter(day) != false }.map { TaskViews.plainText(it) }.toSet()
        val mine = AppPrefs(ctx).movedLog.filter { it.startsWith("$day|") && it.split('|', limit = 3)[2] in later }
        return mine.size to mine.all { it.split('|')[1] == day.plusDays(1).toString() }
    }
}
