package uk.tomlowndes.capture

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One thing to take: `- 🔑 Keys`. [reason] says why it was added today ("rain", "gym"), null for Always. */
data class KitItem(val emoji: String, val name: String, val reason: String? = null)

/** Where a kit item goes: in the bag (Launch Pad and Night Pad), on charge, or to wear (Night Pad only). */
enum class KitGroup { BAG, CHARGE, WEAR }

/**
 * A rule: `- rain · ☂️ Umbrella` or `- event gym · 🎒 Gym bag, 🧴 Towel`. Rules under When fill the bag; rules
 * under Charge or Wear add to those groups.
 */
data class KitRule(val kind: Kind, val arg: String, val items: List<KitItem>, val group: KitGroup = KitGroup.BAG) {
    enum class Kind { RAIN, COLD, EVENT, LONG, WEEKDAY }
}

/**
 * One kit note (kits-backpack-v1). [useWhen] null means no Use when section, so the kit is always on (Pocket);
 * an empty list means it only comes when tapped on.
 */
data class Kit(
    val always: List<KitItem>, val rules: List<KitRule>,
    val charge: List<KitItem> = emptyList(), val wear: List<KitItem> = emptyList(),
    val name: String = Kits.POCKET, val emoji: String = "👖", val path: String? = null,
    val useWhen: List<KitTrigger>? = null,
)

/** What Launch Pad knows about the trip: the next event, the travel line if there is one, the weather, and the day being packed for. */
data class Trip(
    val title: String?, val start: LocalDateTime?, val end: LocalDateTime?,
    val leaveBy: LocalDateTime?, val driveMinutes: Int?, val rainChance: Int, val low: Int?,
    val date: LocalDate? = null,
) {
    /** The day this trip is for: [date] when set, otherwise the event's day. */
    fun packingDate(): LocalDate? = date ?: start?.toLocalDate()
}

/** Where you stand against the leave-by time. */
data class Timing(val minutesLeft: Long?, val lateBy: Long, val arriveAt: LocalTime?)

/**
 * Launch Pad (Hangar, phase 1): the leave-the-house pass. The kit is a plain note: an Always list, plus "When"
 * rules that add items for today's rain, cold, a long trip or an event whose title has a word in it.
 */
object LaunchPad {
    const val KIT = "${FlightNotes.DIR}/Launch Pad kit.md"
    const val RAIN_AT = 50

    val STARTER = """
        # Launch Pad kit

        Always takes these. Under When, each line is a rule, a ·, then what to add.
        Rules: rain, cold, event <word in the title>, long <hours>, weekday.
        Night Pad uses Charge and Wear the evening before. Both take plain items and rules.

        ## Always
        - 🔑 Keys
        - 👛 Wallet
        - 📱 Phone
        - 🎧 Headphones

        ## When
        - rain · ☂️ Umbrella
        - cold · 🧣 Scarf
        - event gym · 🎒 Gym bag, 🧴 Towel
        - event interview · 📁 Portfolio, 📄 CV
        - long 4 · 🔌 Charger, 💊 Meds
    """.trimIndent() + "\n" + NightPad.SECTIONS

    private val ITEM = Regex("^\\s*[-*]\\s+(?!\\[)(.+?)\\s*$")

    fun item(text: String, reason: String? = null): KitItem? {
        val t = Md.plainWiki(text.trim())
        if (t.isEmpty()) return null
        val first = t.substringBefore(" ")
        val hasEmoji = t.contains(" ") && !first.first().isLetterOrDigit()
        return KitItem(if (hasEmoji) first else "•", (if (hasEmoji) t.substringAfter(" ") else t).trim(), reason)
    }

    fun kit(text: String): Kit {
        val always = mutableListOf<KitItem>()
        val rules = mutableListOf<KitRule>()
        val charge = mutableListOf<KitItem>()
        val wear = mutableListOf<KitItem>()
        var useWhen: MutableList<KitTrigger>? = null
        var section = ""
        Md.stripGenerated(text).split("\n").forEach { line ->
            if (line.startsWith("## ")) {
                section = line.removePrefix("## ").trim().lowercase(Locale.UK)
                if (section == "use when" && useWhen == null) useWhen = mutableListOf()
                return@forEach
            }
            val body = ITEM.matchEntire(line)?.groupValues?.get(1) ?: return@forEach
            val group = when (section) { "charge" -> KitGroup.CHARGE; "wear" -> KitGroup.WEAR; else -> KitGroup.BAG }
            when (section) {
                "use when" -> Kits.trigger(body)?.let { useWhen?.add(it) }
                "always" -> item(body)?.let(always::add)
                "when" -> rule(body)?.let(rules::add)
                "charge", "wear" ->
                    if (body.contains("·")) rule(body)?.let { rules += it.copy(group = group) }
                    else item(body)?.let { if (group == KitGroup.CHARGE) charge += it else wear += it }
            }
        }
        return Kit(always, rules, charge, wear, useWhen = useWhen)
    }

    fun rule(body: String): KitRule? {
        if (!body.contains("·")) return null
        val head = body.substringBefore("·").trim().lowercase(Locale.UK)
        val word = head.substringBefore(" ")
        val arg = if (word == "weekday") "" else head.substringAfter(" ", "").trim()
        val kind = when (word) {
            "rain" -> KitRule.Kind.RAIN
            "cold" -> KitRule.Kind.COLD
            "event" -> KitRule.Kind.EVENT
            "long" -> KitRule.Kind.LONG
            "weekday" -> KitRule.Kind.WEEKDAY
            else -> return null
        }
        if (kind == KitRule.Kind.EVENT && arg.isEmpty()) return null
        val reason = when (kind) {
            KitRule.Kind.RAIN -> "rain"; KitRule.Kind.COLD -> "cold"; KitRule.Kind.EVENT -> arg
            KitRule.Kind.LONG -> "long trip"; KitRule.Kind.WEEKDAY -> "weekday"
        }
        val items = body.substringAfter("·").split(",").mapNotNull { item(it, reason) }
        return if (items.isEmpty()) null else KitRule(kind, arg, items)
    }

    internal fun applies(r: KitRule, t: Trip): Boolean = when (r.kind) {
        KitRule.Kind.RAIN -> t.rainChance >= RAIN_AT
        KitRule.Kind.COLD -> (t.low ?: 99) <= (r.arg.toIntOrNull() ?: 5)
        KitRule.Kind.EVENT -> t.title?.lowercase(Locale.UK)?.contains(r.arg) == true
        KitRule.Kind.LONG -> {
            val hours = r.arg.toLongOrNull() ?: 4
            t.start != null && t.end != null && Duration.between(t.start, t.end).toMinutes() >= hours * 60
        }
        KitRule.Kind.WEEKDAY -> t.packingDate()?.dayOfWeek?.let { it >= DayOfWeek.MONDAY && it <= DayOfWeek.FRIDAY } == true
    }

    /** Today's list: Always first, then whatever the rules add. No item appears twice. */
    fun itemsFor(kit: Kit, trip: Trip): List<KitItem> =
        (kit.always + kit.rules.filter { it.group == KitGroup.BAG && applies(it, trip) }.flatMap { it.items }).distinctBy { it.name.lowercase(Locale.UK) }

    /** Running late keeps only the Always items, so you can get out the door. */
    fun essentials(items: List<KitItem>) = items.filter { it.reason == null }

    /** The time to leave: the travel leave-by when there's a route, otherwise the event's start. */
    fun leaveBy(trip: Trip): LocalDateTime? = trip.leaveBy ?: trip.start

    fun timing(trip: Trip, now: LocalDateTime): Timing {
        val by = leaveBy(trip) ?: return Timing(null, 0, null)
        val left = Duration.between(now, by).toMinutes()
        val late = if (now.isAfter(by)) Duration.between(by, now).toMinutes().coerceAtLeast(1) else 0
        val arrive = trip.start?.let { s -> if (late > 0) now.plusMinutes((trip.driveMinutes ?: 0).toLong()).toLocalTime().let { maxOf(it, s.toLocalTime()) } else s.toLocalTime() }
        return Timing(if (late > 0) 0 else left, late, arrive)
    }

    /** The one line above the list: where you're off to and when to leave. */
    fun headline(trip: Trip, timing: Timing): String {
        val title = trip.title ?: return "Heading out"
        val left = timing.minutesLeft ?: return title
        return "$title. " + when {
            left <= 0 -> "Time to go"
            left <= 60 -> "Leave in $left min"
            else -> "Leave at ${leaveBy(trip)?.format(DateTimeFormatter.ofPattern("HH:mm"))}"
        }
    }

    fun load(v: Vault): Kit {
        if (v.entry(KIT) == null) {
            v.mkdirs(FlightNotes.DIR)
            VaultIo.write(v, v.create(FlightNotes.DIR, nameOf(KIT).removeSuffix(".md"), "md"), STARTER)
        }
        val text = VaultIo.read(v, KIT)
        // Kits made before Night Pad get its Charge and Wear sections once.
        NightPad.upgrade(text)?.let { up -> VaultIo.edit(v, KIT) { lines -> lines.clear(); lines.addAll(up.split("\n")) }; return kit(up) }
        return kit(text)
    }

    /** The next timed event today that hasn't started, preferring one with a place (it has a leave-by). */
    fun nextEvent(events: List<CalEvent>, now: LocalDateTime): CalEvent? =
        events.filter { !it.allDay && it.start.toLocalDate() == now.toLocalDate() && it.start.isAfter(now.minusMinutes(30)) && !it.isNow(now) }
            .minByOrNull { it.start }
}

/** Something Heads Up warns you about. */
data class HeadsTarget(val kind: Kind, val label: String, val at: LocalDateTime) {
    enum class Kind { LEAVE, EVENT, FOCUS, NIGHT, COOL, REFILL, PRICE, HOME }
}

/** One buzz: [minutes] before [target]. */
data class HeadsAlert(val at: LocalDateTime, val minutes: Int, val target: HeadsTarget)

/**
 * Heads Up (Hangar, phase 1): gentle buzzes at 10, 5 and 1 minute before a switch (leave-by, an event starting,
 * Focus ending), so time blindness doesn't win. Nothing buzzes in quiet hours.
 */
object HeadsUp {
    val STAGES = listOf(15, 10, 5, 1)
    /** One warning by default (quiet-day-v1). Three stages are still a choice in Settings. */
    val DEFAULT = listOf(10)
    val THREE = listOf(10, 5, 1)

    fun parseStages(saved: String?): List<Int> =
        saved?.split(",")?.mapNotNull { it.trim().toIntOrNull() }?.filter { it in STAGES }?.distinct()?.sortedDescending()
            ?.takeIf { it.isNotEmpty() } ?: DEFAULT

    fun formatStages(s: List<Int>) = s.distinct().sortedDescending().joinToString(",")

    fun quiet(t: LocalTime, from: LocalTime, to: LocalTime): Boolean =
        if (from <= to) !t.isBefore(from) && t.isBefore(to) else !t.isBefore(from) || t.isBefore(to)

    /** Every buzz still to come, soonest first. A leave-by and an event at the same moment only buzz once. */
    fun plan(
        targets: List<HeadsTarget>, now: LocalDateTime, stages: List<Int> = DEFAULT,
        quietFrom: LocalTime = LocalTime.of(21, 0), quietTo: LocalTime = LocalTime.of(7, 0),
    ): List<HeadsAlert> {
        val ts = targets.sortedBy { it.kind.ordinal }.distinctBy { it.at.withSecond(0).withNano(0) }
        return ts.flatMap { t -> stages.map { m -> HeadsAlert(t.at.minusMinutes(m.toLong()), m, t) } }
            .filter { it.at.isAfter(now) && !quiet(it.at.toLocalTime(), quietFrom, quietTo) }
            .sortedBy { it.at }
    }

    /** The notification's words for a buzz. */
    fun words(a: HeadsAlert): Pair<String, String> {
        val m = a.minutes
        val t = a.target
        return when (t.kind) {
            HeadsTarget.Kind.LEAVE -> when {
                m >= 10 -> "$m min until you leave" to "${t.label} · start wrapping up"
                m > 1 -> "$m min · shoes and coat" to "Tap to open Launch Pad"
                else -> "1 min · time to go" to t.label
            }
            HeadsTarget.Kind.EVENT -> (if (m > 1) "$m min until ${t.label}" else "${t.label} starts in 1 min") to
                (if (m >= 10) "Start wrapping up" else "Time to switch")
            HeadsTarget.Kind.FOCUS -> (if (m > 1) "$m min left in Focus" else "Focus ends in 1 min") to
                (if (m >= 5) "Note where you are, so it's easy to pick up" else t.label)
            HeadsTarget.Kind.NIGHT -> "☾ Pack for tomorrow" to "${t.label} · open Night Pad"
            HeadsTarget.Kind.COOL -> "❄ ${t.label}: still want it?" to "The wait's up · open Cool-off"
            HeadsTarget.Kind.REFILL -> "✚ Reorder ${t.label}" to "About a week left · open Refill"
            HeadsTarget.Kind.PRICE -> "📉 ${t.label}" to "Price drop while it cools · open Cool-off"
            HeadsTarget.Kind.HOME -> "🏠 ${t.label}" to "Still on after you've left · open Did I?"
        }
    }
}

/** One line on the Night Pad pass. [kit] names the kit it's from when it isn't Pocket. */
data class NightItem(val group: KitGroup, val item: KitItem, val kit: String? = null)

/**
 * Night Pad (hangar-phase2): the evening version of Launch Pad. It reads tomorrow's first event and forecast and
 * lists what to charge, pack and lay out tonight. Bag ticks carry over, so Launch Pad starts with them done.
 */
object NightPad {
    /** Added to the starter kit, and once to kits made before Night Pad. */
    val SECTIONS = """

        ## Charge
        - 📱 Phone
        - 🎧 Headphones

        ## Wear
        - rain · 🧥 Waterproof
        - cold · 🧣 Warm coat
    """.trimIndent() + "\n"

    /** From this hour, Hangar's Right now card shows Night Pad. */
    const val FROM_HOUR = 19
    const val READY_MINUTES = 60

    fun upgrade(text: String): String? =
        if (text.lines().any { it.trim().lowercase(Locale.UK).let { l -> l == "## charge" || l == "## wear" } }) null
        else text.trimEnd() + "\n" + SECTIONS

    /** Tonight's list. With nothing planned tomorrow it's only the Charge group. */
    fun items(kit: Kit, trip: Trip): List<NightItem> {
        fun ruled(g: KitGroup) = kit.rules.filter { it.group == g && LaunchPad.applies(it, trip) }.flatMap { it.items }
        val out = (kit.charge + ruled(KitGroup.CHARGE)).map { NightItem(KitGroup.CHARGE, it) }.toMutableList()
        if (trip.title != null) {
            out += ruled(KitGroup.BAG).map { NightItem(KitGroup.BAG, it) }
            out += (kit.wear + ruled(KitGroup.WEAR)).map { NightItem(KitGroup.WEAR, it) }
        }
        return out.distinctBy { it.item.name.lowercase(Locale.UK) }
    }

    /**
     * Tonight's list across kits (kits-backpack-v1). Charge and Wear come from every kit due tomorrow. A kit with a
     * Use when (Backpack) is packed whole tonight, Always and all; Pocket only packs its rule extras, as before.
     */
    fun items(kits: List<Kit>, trip: Trip): List<NightItem> {
        val due = kits.filter { Kits.auto(it, trip) }
        val out = mutableListOf<NightItem>()
        fun tag(k: Kit) = k.name.takeIf { k.useWhen != null }
        due.forEach { k -> items(k, trip).filter { it.group == KitGroup.CHARGE }.forEach { out += it.copy(kit = tag(k)) } }
        if (trip.title != null) {
            due.forEach { k ->
                if (k.useWhen != null) LaunchPad.itemsFor(k, trip).forEach { out += NightItem(KitGroup.BAG, it, k.name) }
                else items(k, trip).filter { it.group == KitGroup.BAG }.forEach { out += it }
            }
            due.forEach { k -> items(k, trip).filter { it.group == KitGroup.WEAR }.forEach { out += it.copy(kit = tag(k)) } }
        }
        return out.distinctBy { it.item.name.lowercase(Locale.UK) }
    }

    /** Tomorrow's first timed event. */
    fun firstTomorrow(events: List<CalEvent>, now: LocalDateTime): CalEvent? {
        val day = now.toLocalDate().plusDays(1)
        return events.filter { !it.allDay && it.start.toLocalDate() == day }.minByOrNull { it.start }
    }

    /** The alarm that leaves [readyMinutes] to get ready before the leave-by time. */
    fun wakeAt(trip: Trip, readyMinutes: Int = READY_MINUTES): LocalDateTime? =
        LaunchPad.leaveBy(trip)?.minusMinutes(readyMinutes.toLong())

    fun nudge(now: LocalDateTime) = now.hour >= FROM_HOUR

    /** Tonight's print (night-pad-kits-v1): what's still to do, by Charge, Bag and Wear, with tomorrow's first event. */
    fun printDoc(items: List<NightItem>, done: Set<String>, trip: Trip, day: java.time.LocalDate): ListDoc {
        val heads = mapOf(KitGroup.CHARGE to "CHARGE", KitGroup.BAG to "BAG", KitGroup.WEAR to "WEAR")
        val groups = listOf(KitGroup.CHARGE, KitGroup.BAG, KitGroup.WEAR).mapNotNull { g ->
            items.filter { it.group == g && it.item.name !in done }
                .map { i -> "${i.item.emoji} ${i.item.name}".trim() + (i.item.reason?.let { " · $it" } ?: "") }
                .takeIf { it.isNotEmpty() }?.let { ListGroup(heads.getValue(g), it) }
        }
        val n = groups.sumOf { it.items.size }
        val hm = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
        val first = trip.title?.let { t -> listOfNotNull("$t ${trip.start?.format(hm).orEmpty()}".trim(), LaunchPad.leaveBy(trip)?.let { "leave ${it.format(hm)}" }).joinToString(" · ") }
        val date = day.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))
        return ListDoc("☾ NIGHT PAD", listOfNotNull(date, "$n to do", first).joinToString(" · "), groups)
    }
}
