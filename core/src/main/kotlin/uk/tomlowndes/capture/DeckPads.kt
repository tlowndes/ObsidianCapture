package uk.tomlowndes.capture

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Up next on the Deck (deck-pads-calendar-v1): the next few calendar events across the coming week, soonest first.
 * Finished events drop off; an all-day event counts until its day is over.
 */
object UpNext {
    const val SHOW = 3
    const val DAYS = 7L
    /** The first event gets an "in 50m" when it starts within this many minutes. */
    const val SOON_MIN = 120L
    private val HM = DateTimeFormatter.ofPattern("HH:mm")
    private val DAY = DateTimeFormatter.ofPattern("EEE", Locale.UK)

    fun events(all: List<CalEvent>, now: LocalDateTime, n: Int = SHOW, days: Long = DAYS): List<CalEvent> {
        val until = now.toLocalDate().plusDays(days + 1).atStartOfDay()
        return all.asSequence()
            .filter { it.end.isAfter(now) && it.start.isBefore(until) }
            // Today's all-day events (started earlier) sort as today, before today's timed ones.
            .sortedWith(compareBy<CalEvent>({ maxOf(it.start.toLocalDate(), now.toLocalDate()) }, { !it.allDay }, { it.start }))
            .distinctBy { Triple(it.title.lowercase(Locale.UK), it.start, it.allDay) }
            .take(n).toList()
    }

    /** The left column: the time and "today" for today, otherwise the day and the time ("Fri" / "19:30"). */
    fun whenLines(e: CalEvent, now: LocalDateTime): Pair<String, String> {
        val today = now.toLocalDate()
        val day = maxOf(e.start.toLocalDate(), today)
        val time = if (e.allDay) "all day" else e.start.format(HM)
        return when (day) {
            today -> if (e.allDay) "Today" to "all day" else time to if (e.isNow(now)) "now" else "today"
            today.plusDays(1) -> "Tmrw" to time
            else -> day.format(DAY) to time
        }
    }

    /** "now", "in 50m" or "in 1h 55m" for an event starting soon, else null. */
    fun soon(e: CalEvent, now: LocalDateTime, within: Long = SOON_MIN): String? {
        if (e.allDay) return null
        if (e.isNow(now)) return "now"
        val m = Duration.between(now, e.start).toMinutes()
        if (m < 0 || m > within) return null
        return when {
            m < 1 -> "starting"
            m < 60 -> "in ${m}m"
            m % 60 == 0L -> "in ${m / 60}h"
            else -> "in ${m / 60}h ${m % 60}m"
        }
    }
}

/**
 * Which pad the Deck shows (deck-pads-calendar-v1): Launch Pad in the morning, until you leave (or noon with no
 * leave time), and Night Pad from [NightPad.FROM_HOUR]. Midday shows neither.
 */
object DeckPad {
    enum class Pad { LAUNCH, NIGHT }

    const val LAUNCH_FROM = 5
    const val LAUNCH_UNTIL = 12
    /** Minutes after the leave-by time that Launch Pad stays, in case you're running late. */
    const val LATE_GRACE = 30L

    fun which(now: LocalDateTime, leaveBy: LocalDateTime?, launch: Boolean = true, night: Boolean = true): Pad? {
        val h = now.hour
        if (night && h >= NightPad.FROM_HOUR) return Pad.NIGHT
        if (!launch || h < LAUNCH_FROM) return null
        val by = leaveBy?.takeIf { it.toLocalDate() == now.toLocalDate() }
        // A leave time later than noon keeps the card until then; an early one lets it go once you're out the door.
        if (by != null) return if (now.isBefore(by.plusMinutes(LATE_GRACE))) Pad.LAUNCH else null
        return if (h < LAUNCH_UNTIL) Pad.LAUNCH else null
    }

    /** The big line: "25 min until you leave", "Time to go", "Running 5 min late" or "Ready for the day". */
    fun launchHeadline(t: Timing): String = when {
        t.lateBy > 0 -> "Running ${t.lateBy} min late"
        t.minutesLeft == null -> "Ready for the day"
        t.minutesLeft <= 0 -> "Time to go"
        t.minutesLeft >= 120 -> "Leave in ${t.minutesLeft / 60}h ${t.minutesLeft % 60}m".replace(" 0m", "")
        else -> "${t.minutesLeft} min until you leave"
    }

    /** The button word for a Night Pad item. */
    fun nightVerb(i: NightItem): String {
        val n = i.item.name.lowercase(Locale.UK)
        return when (i.group) { KitGroup.CHARGE -> "$n on charge"; KitGroup.BAG -> "pack $n"; KitGroup.WEAR -> "lay out $n" }
    }

    /** A kit chip's small line: how many are left on a pack list part done, or that a check is due. */
    fun listNote(p: PackList, lists: List<PackList>, today: LocalDate): String? {
        val c = PackLists.count(p, lists)
        return when {
            p.kind == PackKind.PACK && c.done > 0 && !c.full -> "${c.total - c.done} left"
            PackLists.due(p, today) -> "check due"
            else -> null
        }
    }
}
