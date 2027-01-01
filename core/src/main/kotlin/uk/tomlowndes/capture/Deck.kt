package uk.tomlowndes.capture

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** The cards Flight Deck can show on home, in their default order. */
enum class HomeCard(val label: String) {
    NEXT_STEP("Next step"), WEATHER("Weather & travel"), TODAY("Today"), PROJECTS("Projects"),
    TOP_TASKS("Top tasks"), HABITS("Habits"), STUCK("Stuck? Pick one."), READ_LATER("Read it later"), JOBS("Jobs"),
    // Added in v1.16 (build queue). Plan today and Mood show near the top at their time of day while switched on.
    PLAN("Plan today · Shut down"), MOOD("Mood at night"), HIGHLIGHTS("Journal check-in"),
    // Added in Stage 1 (home-life-v1): chores that decay, and one passage from your reading.
    CHORES("Home chores"), READING("From your reading"),
    // Added in Stage 4 (proton-inbox-v1, meals-spend-v1): the email digest and spend from receipts.
    INBOX("Inbox"), SPEND("Spent this month"),
    // Tiles under More that used to always show (care-welcome-v1); Errands keeps its tile.
    MEALS("Meals tile"), PEOPLE("People tile"), LEARN("Learn tile"),
    // The morning email as a card at the top (daily-brief-v1).
    BRIEF("Daily Brief"),
    // The Worklog card above Up next (worklog-deck-card-v2). Shows once Worklog is set up.
    WORKLOG("Worklog"),
    // Vault shortcut, off until switched on in What's on screen. Not drawn as a Deck card.
    RECIPES("Recipes"),
    // Ticket Rail on the Deck (v2): Off hides it; empty rails hide themselves.
    RAIL("Ticket Rail")
}

/**
 * Cards that start switched off (quiet-day-v1). New installs get them off; an existing layout is asked once
 * ([DeckConfig.quietAsked]) and keeps whatever it already had until then.
 */
val QUIET_CARDS = setOf(HomeCard.PROJECTS, HomeCard.JOBS, HomeCard.INBOX, HomeCard.SPEND, HomeCard.READING)

/**
 * The second, later round (care-welcome-v1, "A bit quieter still?"): Shut down covers mood and the journal, and the
 * More tiles that always showed. Asked once too ([DeckConfig.quietStillAsked]), after the first round.
 */
val QUIET_STILL = setOf(HomeCard.READ_LATER, HomeCard.MOOD, HomeCard.HIGHLIGHTS, HomeCard.MEALS, HomeCard.PEOPLE, HomeCard.LEARN, HomeCard.RECIPES)

/** Cards that pop up at the top at their time of day rather than sitting in the order. */
val TIMED_CARDS = setOf(HomeCard.PLAN, HomeCard.MOOD, HomeCard.BRIEF)

/** Card order and which cards are switched off, from Settings › Cards on home. */
/** Newer cards that belong somewhere other than the end: the Inbox under Today, Spend after Top tasks. */
private val FOLLOWS = mapOf(HomeCard.INBOX to HomeCard.TODAY, HomeCard.SPEND to HomeCard.TOP_TASKS)

/** Every card in its default place. */
fun defaultCardOrder(): List<HomeCard> = DeckLayout(emptyList(), emptySet()).normalised().order

data class DeckLayout(
    val order: List<HomeCard> = defaultCardOrder(), val hidden: Set<HomeCard> = QUIET_CARDS + QUIET_STILL,
    /** The phone Deck's own order (deck-arrange-v1); empty means the usual one. Saved with [DeckConfig.saveBlocks]. */
    val blocks: List<DeckItem> = emptyList(),
    /** The Hangar tools shown as full cards on the phone Deck instead of small tiles (deck-cards-v1), oldest first. */
    val toolCards: List<HangarTool> = DeckItem.STARTER,
    /** Sections hidden from the phone Deck with ✕ in Arrange (deck-flow-v4). Separate from [hidden], so Windows and the parts they share stay as they are. */
    val hiddenBlocks: Set<DeckBlock> = emptySet(),
) {
    /** Cards to show, in order. On a low-energy day Stuck? moves to the top. */
    fun visible(lowEnergy: Boolean): List<HomeCard> {
        val on = order.filter { it !in hidden }
        return if (lowEnergy && HomeCard.STUCK in on) listOf(HomeCard.STUCK) + (on - HomeCard.STUCK) else on
    }

    fun moved(from: Int, to: Int): DeckLayout {
        if (from == to || from !in order.indices || to !in order.indices) return this
        val list = order.toMutableList()
        list.add(to, list.removeAt(from))
        return copy(order = list)
    }

    /**
     * Drag on the Deck (deck-drag-v1): puts [card] just before [before] in the saved order, or straight after the
     * last of [after] when dropped at the end of a list. Hidden cards keep their places.
     */
    fun placed(card: HomeCard, before: HomeCard?, after: List<HomeCard> = emptyList()): DeckLayout {
        if (card == before) return this
        val list = order.toMutableList()
        if (!list.remove(card)) return this
        val at = when {
            before != null && before in list -> list.indexOf(before)
            else -> after.filter { it != card && it in list }.maxOfOrNull { list.indexOf(it) + 1 } ?: return this
        }
        list.add(at, card)
        return copy(order = list)
    }

    /** The quiet cards that are still on. */
    val loudCards get() = QUIET_CARDS.filter { it in order && it !in hidden }

    /** Switches every quiet card off except those in [keep]. Nothing else changes. */
    fun quieted(keep: Set<HomeCard> = emptySet()): DeckLayout = copy(hidden = hidden + (QUIET_CARDS - keep))

    /** The second round's cards that are still on. */
    val loudStill get() = QUIET_STILL.filter { it in order && it !in hidden }

    /** Switches every second-round card off except those in [keep]. */
    fun quietedStill(keep: Set<HomeCard> = emptySet()): DeckLayout = copy(hidden = hidden + (QUIET_STILL - keep))

    fun toggled(card: HomeCard): DeckLayout = copy(hidden = if (card in hidden) hidden - card else hidden + card)

    val onCount get() = order.count { it !in hidden }

    /**
     * Any card missing from a saved order (added in a later version) goes straight after the card it follows by
     * default, or on the end when that card isn't there either.
     */
    fun normalised(): DeckLayout {
        val list = order.distinct().toMutableList()
        val all = HomeCard.values()
        all.filter { it !in list }.forEach { card ->
            val before = FOLLOWS[card]?.takeIf { it in list } ?: all.take(card.ordinal).lastOrNull { it in list }
            if (before == null) list.add(card) else list.add(list.indexOf(before) + 1, card)
        }
        return copy(order = list)
    }
}

/**
 * The phone Deck's blocks under the Next step hero (tidy-v1), each dragged on its own (deck-drag-v1).
 * Weather and the agenda are separate: the agenda is the calendar card.
 * A block sits where its first card is in the shared order, More where its last card is. The default order
 * puts the agenda straight after the weather. A saved order that never listed the calendar gets it there too,
 * via [DeckLayout.normalised], and every other card stays put.
 */
enum class DeckSection(val cards: List<HomeCard>) {
    WEATHER(listOf(HomeCard.WEATHER)),
    AGENDA(listOf(HomeCard.TODAY, HomeCard.CHORES)),
    INBOX(listOf(HomeCard.INBOX)),
    TOP_TASKS(listOf(HomeCard.TOP_TASKS)),
    SPEND(listOf(HomeCard.SPEND)),
    MORE(listOf(HomeCard.PROJECTS, HomeCard.HIGHLIGHTS, HomeCard.READING));

    fun at(order: List<HomeCard>): Int {
        val places = cards.map { order.indexOf(it) }.filter { it >= 0 }
        return (if (this == MORE) places.maxOrNull() else places.minOrNull()) ?: Int.MAX_VALUE
    }

    companion object {
        fun inOrder(layout: DeckLayout): List<DeckSection> = values().sortedBy { it.at(layout.order) }

        /** Moves all of [section]'s cards, together, to just before [before]'s cards, or after the others when null. */
        fun moved(layout: DeckLayout, section: DeckSection, before: DeckSection?): DeckLayout {
            if (section == before) return layout
            val list = layout.order.filter { it !in section.cards }.toMutableList()
            val block = section.cards.filter { it in layout.order }
            val at = if (before != null) before.cards.map { list.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: list.size
            else values().filter { it != section }.flatMap { it.cards }.maxOfOrNull { list.indexOf(it) + 1 } ?: list.size
            list.addAll(at, block)
            return layout.copy(order = list)
        }
    }
}

/**
 * Every section of the phone Deck, in its usual order (deck-flow-v4): your day, what to do, what you're keeping track
 * of, then tools. Arrange the Deck moves and hides them; [cards] are the switches in What's on screen that also turn
 * each one off. Also today and Tools have none, because they follow what's in them.
 * Windows keeps using [DeckLayout.order], so arranging the phone never moves the PC's columns.
 */
enum class DeckBlock(val label: String, val cards: List<HomeCard>) {
    WEATHER("Weather", listOf(HomeCard.WEATHER)),
    BRIEF("Daily Brief", listOf(HomeCard.BRIEF)),
    /** The task in hand, what follows it, and anything late, in one card. */
    NOW("Now", listOf(HomeCard.NEXT_STEP, HomeCard.PLAN, HomeCard.TOP_TASKS)),
    UP_NEXT("Up next", listOf(HomeCard.TODAY)),
    ALSO("Also today", emptyList()),
    RAIL("Ticket Rail", listOf(HomeCard.RAIL)),
    WORKLOG("Worklog", listOf(HomeCard.WORKLOG)),
    SPEND("Spent this month", listOf(HomeCard.SPEND)),
    MORE("Reading", listOf(HomeCard.READING)),
    TOOLS("Tools", emptyList());

    /** True unless everything in it is switched off in What's on screen. */
    fun shown(hidden: Set<HomeCard>) = cards.isEmpty() || cards.any { it !in hidden }

    /** True when the phone Deck draws it. */
    fun shown(l: DeckLayout) = this !in l.hiddenBlocks && shown(l.hidden)
}

/** One row of the phone Deck: a [block], or a Hangar [tool] shown as a full card (deck-cards-v1). Both move the same way. */
data class DeckItem(val block: DeckBlock? = null, val tool: HangarTool? = null) {
    /** How it's saved: "NOW", or "tool:drinks". */
    val id: String get() = block?.name ?: "$TOOL${tool?.id}"
    val label: String get() = block?.label ?: tool?.title.orEmpty()

    companion object {
        private const val TOOL = "tool:"

        /** The tools that start as cards. */
        val STARTER = listOf(HangarTool.DRINKS)

        fun byId(id: String): DeckItem? =
            if (id.startsWith(TOOL)) HangarTool.byId(id.removePrefix(TOOL))?.let { DeckItem(tool = it) }
            else DeckBlock.values().firstOrNull { it.name == id }?.let { DeckItem(it) }

        /** The usual order, with the tools that have a card after Also today. Projects leads them, as it's only a slim row until it's opened. */
        fun usual(layout: DeckLayout): List<DeckItem> = DeckBlock.values().flatMap { b ->
            listOf(DeckItem(b)) + if (b == DeckBlock.ALSO) layout.toolCards.sortedBy { it != HangarTool.PROJECTS }.map { DeckItem(tool = it) } else emptyList()
        }

        /** Every row in the order to draw. One missing from the saved order goes after the one it usually follows. */
        fun inOrder(layout: DeckLayout): List<DeckItem> {
            val usual = usual(layout)
            val list = layout.blocks.distinct().filter { it in usual }.toMutableList()
            if (list.isEmpty()) return usual
            usual.forEachIndexed { i, b ->
                if (b !in list) list.add(usual.take(i).lastOrNull { it in list }?.let { list.indexOf(it) + 1 } ?: 0, b)
            }
            return list
        }

        /** [order] with the row at [from] moved to [to], both counted among those [shown]. Hidden ones keep their places. */
        fun moved(order: List<DeckItem>, shown: List<DeckItem>, from: Int, to: Int): List<DeckItem> {
            if (from == to || from !in shown.indices || to !in shown.indices) return order
            val item = shown[from]
            val target = shown[to]
            val list = (order - item).toMutableList()
            list.add(list.indexOf(target) + (if (to > from) 1 else 0), item)
            return list
        }
    }
}

/**
 * Flight Deck settings kept in the vault (`99 - Meta/Flight Deck/capture-config.json`) so Obsidian Sync carries them.
 * Other keys in the file are kept as they are.
 */
object DeckConfig {
    const val PATH = "${MetaPaths.HOME}/capture-config.json"

    fun layout(json: String?): DeckLayout {
        val o = parse(json)
        val names = o.optJSONArray("cards") ?: return DeckLayout(blocks = blocks(o), toolCards = toolCards(o), hiddenBlocks = hiddenBlocks(o))
        val hidden = o.optJSONArray("hiddenCards")
        fun cards(a: JSONArray?) = (0 until (a?.length() ?: 0)).mapNotNull { i ->
            HomeCard.values().firstOrNull { it.name == a!!.optString(i) }
        }
        val known = cards(names).toSet()
        var layout = DeckLayout(cards(names), cards(hidden).toSet(), blocks(o), toolCards(o), hiddenBlocks(o)).normalised()
        // Recipes is opt-in. A layout saved before it existed does not name it, so it stays off.
        if (HomeCard.RECIPES !in known) layout = layout.copy(hidden = layout.hidden + HomeCard.RECIPES)
        return layout
    }

    // ---- Arrange the Deck (deck-arrange-v1): the phone's own order, in its own key so nothing else rewrites it ----

    private const val BLOCKS = "deckBlocks"
    private const val TOOL_CARDS = "deckCards"
    private const val HIDDEN_BLOCKS = "deckHidden"
    private const val FLOW = "deckFlow"

    private fun blocks(o: JSONObject): List<DeckItem> = o.optJSONArray(BLOCKS).let { a ->
        (0 until (a?.length() ?: 0)).mapNotNull { i -> DeckItem.byId(a!!.optString(i)) }.distinct()
    }

    private fun hiddenBlocks(o: JSONObject): Set<DeckBlock> = o.optJSONArray(HIDDEN_BLOCKS).let { a ->
        (0 until (a?.length() ?: 0)).mapNotNull { i -> DeckBlock.values().firstOrNull { it.name == a!!.optString(i) } }.toSet()
    }

    /** [json] with just which sections are hidden from the phone Deck. */
    fun withHiddenBlocks(json: String?, hidden: Set<DeckBlock>): String =
        parse(json).put(HIDDEN_BLOCKS, JSONArray(DeckBlock.values().filter { it in hidden }.map { it.name })).toString(2)

    /** True once this vault's phone Deck has been put in the new usual order (see [withFlow]). */
    fun flowed(json: String?): Boolean = parse(json).optBoolean(FLOW, false)

    /** The new usual order arrives once (deck-flow-v4, Tom's pick): an order dragged before it is cleared. Dragging after that sticks. */
    fun withFlow(json: String?): String = parse(json).apply { remove(BLOCKS) }.put(FLOW, true).toString(2)

    /** The tools shown as cards. None saved yet means the starter ones; an empty list means none. */
    private fun toolCards(o: JSONObject): List<HangarTool> = o.optJSONArray(TOOL_CARDS)?.let { a ->
        (0 until a.length()).mapNotNull { i -> HangarTool.byId(a.optString(i)) }.distinct()
    } ?: DeckItem.STARTER

    /** [json] with just which tools have a card; the order and everything else stay as they are. */
    fun withToolCards(json: String?, toolCards: List<HangarTool>): String =
        parse(json).put(TOOL_CARDS, JSONArray(toolCards.map { it.id })).toString(2)

    /** [json] with the phone Deck's order, its tool cards and what's hidden; an empty order goes back to the usual one. */
    fun withBlocks(json: String?, blocks: List<DeckItem>, toolCards: List<HangarTool>, hidden: Set<DeckBlock> = emptySet()): String {
        val o = JSONObject(withHiddenBlocks(json, hidden))
        if (blocks.isEmpty()) o.remove(BLOCKS) else o.put(BLOCKS, JSONArray(blocks.map { it.id }))
        o.put(TOOL_CARDS, JSONArray(toolCards.map { it.id }))
        return o.toString(2)
    }

    fun saveBlocks(v: Vault, l: DeckLayout) {
        if (v.entry(PATH) == null) {
            v.mkdirs(parentOf(PATH))
            v.create(parentOf(PATH), nameOf(PATH).removeSuffix(".json"), "json")
        }
        VaultIo.write(v, PATH, withBlocks(v.read(PATH), l.blocks, l.toolCards, l.hiddenBlocks))
    }

    fun withLayout(json: String?, layout: DeckLayout): String {
        val o = parse(json)
        o.put("cards", JSONArray(layout.order.map { it.name }))
        o.put("hiddenCards", JSONArray(layout.order.filter { it in layout.hidden }.map { it.name }))
        return o.toString(2)
    }

    private fun parse(json: String?): JSONObject =
        json?.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()

    fun load(v: Vault): DeckLayout = layout(v.read(PATH))

    // ---- A quieter Deck? (quiet-day-v1): asked once, on any device ----

    private const val QUIET_KEY = "quietAsked"

    /** True once the quieter-Deck question has been answered (either way) on any device. */
    fun quietAsked(json: String?): Boolean = parse(json).optBoolean(QUIET_KEY, false)

    /** True when this vault's saved layout should be asked: answered on no device, and a quiet card is still on. */
    fun shouldAskQuiet(json: String?): Boolean = !quietAsked(json) && parse(json).has("cards") && layout(json).loudCards.isNotEmpty()

    fun withQuietAsked(json: String?): String = parse(json).put(QUIET_KEY, true).toString(2)

    fun loadShouldAskQuiet(v: Vault): Boolean = shouldAskQuiet(v.read(PATH))

    /** Saves [layout] and marks the question answered, in one write. */
    fun saveQuiet(v: Vault, layout: DeckLayout) {
        save(v, layout)
        VaultIo.write(v, PATH, withQuietAsked(v.read(PATH)))
    }

    // ---- A bit quieter still? (care-welcome-v1): the second round, asked once after the first ----

    private const val STILL_KEY = "quietStillAsked"

    fun quietStillAsked(json: String?): Boolean = parse(json).optBoolean(STILL_KEY, false)

    /** Asked when the first round isn't waiting, this round wasn't answered on any device, and one of its cards is on. */
    fun shouldAskQuietStill(json: String?): Boolean =
        !shouldAskQuiet(json) && !quietStillAsked(json) && parse(json).has("cards") && layout(json).loudStill.isNotEmpty()

    fun loadShouldAskQuietStill(v: Vault): Boolean = shouldAskQuietStill(v.read(PATH))

    /** Saves [layout] and marks the second round answered, in one write. */
    fun saveQuietStill(v: Vault, layout: DeckLayout) {
        save(v, layout)
        VaultIo.write(v, PATH, parse(v.read(PATH)).put(STILL_KEY, true).toString(2))
    }

    // ---- Hangar order (hangar-windows-v1): the phone and Windows share it ----

    /** The Hangar list as saved here ("inbox,didi,…"), or null before either device has saved one. */
    fun hangar(json: String?): String? = parse(json).optString("hangar", "").takeIf { it.isNotBlank() }

    fun withHangar(json: String?, saved: String): String = parse(json).put("hangar", saved).toString(2)

    fun loadHangar(v: Vault): List<HangarTool>? = Hangar.parse(hangar(v.read(PATH)))

    /** Saves the Hangar list; [at] (epoch millis) stamps it as a change made here, so the other device takes it. */
    fun saveHangar(v: Vault, tools: List<HangarTool>, at: Long? = null) {
        if (v.entry(PATH) == null) {
            v.mkdirs(parentOf(PATH))
            v.create(parentOf(PATH), nameOf(PATH).removeSuffix(".json"), "json")
        }
        val json = withHangar(v.read(PATH), Hangar.format(tools))
        VaultIo.write(v, PATH, if (at == null) json else JSONObject(json).put("hangarAt", at).toString(2))
    }

    fun save(v: Vault, layout: DeckLayout) {
        if (v.entry(PATH) == null) {
            v.mkdirs(parentOf(PATH))
            v.create(parentOf(PATH), nameOf(PATH).removeSuffix(".json"), "json")
        }
        VaultIo.write(v, PATH, withLayout(v.read(PATH), layout))
    }

    // ---- Plan today / Shut down done (kept here so the phone and Windows agree) ----

    /** The day ("2026-11-12") Plan today and Shut down were last done on any device; "" if never. */
    fun dayDone(json: String?): DayDone {
        val o = parse(json)
        val picks = o.optJSONArray("picks")
        return DayDone(
            o.optString("plannedOn", ""), o.optString("shutDownOn", ""),
            (0 until (picks?.length() ?: 0)).map { picks!!.optString(it) }.filter { it.isNotEmpty() }, o.optString("picksOn", ""),
        )
    }

    /** [json] with [key] set to [day], unless it already holds a later day. */
    fun withDone(json: String?, key: String, day: LocalDate): String {
        val o = parse(json)
        val had = o.optString(key, "")
        if (had < day.toString()) o.put(key, day.toString())
        return o.toString(2)
    }

    fun loadDayDone(v: Vault): DayDone = dayDone(v.read(PATH))

    fun markPlanned(v: Vault, day: LocalDate) = mark(v, "plannedOn", day)

    /** Plan today done, with what was picked and in what order (daily-flow-v2), as [DayQueue.key]s. */
    fun markPlanned(v: Vault, day: LocalDate, picks: List<String>) {
        mark(v, "plannedOn", day)
        VaultIo.write(v, PATH, withPicks(v.read(PATH), day, picks))
    }

    /** [json] with [day]'s picks, replacing any before. */
    fun withPicks(json: String?, day: LocalDate, picks: List<String>): String =
        parse(json).put("picksOn", day.toString()).put("picks", JSONArray(picks)).toString(2)

    fun markShutDown(v: Vault, day: LocalDate) = mark(v, "shutDownOn", day)

    /** Shut down done, with [first] (a [DayQueue.key]) as tomorrow's first pick, ready ticked on the Deck in the morning. */
    fun markShutDown(v: Vault, day: LocalDate, first: String?) {
        markShutDown(v, day)
        if (first != null) VaultIo.write(v, PATH, withPicks(v.read(PATH), day.plusDays(1), listOf(first)))
    }

    private fun mark(v: Vault, key: String, day: LocalDate) {
        if (v.entry(PATH) == null) {
            v.mkdirs(parentOf(PATH))
            v.create(parentOf(PATH), nameOf(PATH).removeSuffix(".json"), "json")
        }
        VaultIo.write(v, PATH, withDone(v.read(PATH), key, day))
    }
}

/** Daily highlights already kept or skipped on any device (short ids from [Highlights.key]), in `capture-config.json`. */
object HighlightsSeen {
    private const val KEY = "highlightsSeen"
    private const val MAX = 1000

    fun read(json: String?): Set<String> {
        val a = json?.takeIf { it.isNotBlank() }?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }?.optJSONArray(KEY)
            ?: return emptySet()
        return (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }.toSet()
    }

    /** [json] with [add] appended to the seen list (oldest dropped past [MAX]); other keys kept. */
    fun with(json: String?, add: Collection<String>): String {
        val o = json?.takeIf { it.isNotBlank() }?.let { runCatching { org.json.JSONObject(it) }.getOrNull() } ?: org.json.JSONObject()
        val list = read(json).toMutableList().let { have -> (have + add.filter { it !in have }).distinct() }.takeLast(MAX)
        o.put(KEY, JSONArray(list))
        return o.toString(2)
    }

    fun load(v: Vault): Set<String> = read(v.read(DeckConfig.PATH))

    fun add(v: Vault, keys: Collection<String>): Set<String> {
        val path = DeckConfig.PATH
        if (v.entry(path) == null) {
            v.mkdirs(parentOf(path))
            v.create(parentOf(path), nameOf(path).removeSuffix(".json"), "json")
        }
        val now = v.read(path)
        if (keys.all { it in read(now) }) return read(now)
        val out = with(now, keys)
        VaultIo.write(v, path, out)
        return read(out)
    }
}

/** When Plan today / Shut down were last done, from `capture-config.json`. */
data class DayDone(val plannedOn: String = "", val shutDownOn: String = "", val picks: List<String> = emptyList(), val picksOn: String = "") {
    fun planned(day: LocalDate) = plannedOn == day.toString()
    /** What was picked for [day], in order; empty when that day wasn't planned on a version that keeps picks. */
    fun picks(day: LocalDate) = if (picksOn == day.toString()) picks else emptyList()
    fun shutDown(day: LocalDate) = shutDownOn == day.toString()
}

/** Picking what Flight Deck shows from the vault's tasks. */
object Deck {
    /** Rough minutes from `⏱ 15m`, or null if the task doesn't say. */
    fun minutes(t: TaskItem): Int? = TaskRules.minutes(t.raw)

    /**
     * Open tasks in the Tasks tab's order: dated ones earliest due first (so overdue first), then undated ones as they
     * sit in the vault. Leaves out ones put off today and, if set, long ones.
     */
    fun ranked(tasks: List<TaskItem>, skipped: Set<String> = emptySet(), maxMinutes: Int? = null): List<TaskItem> =
        tasks.asSequence()
            .filter { it.raw !in skipped }
            .filter { maxMinutes == null || (minutes(it) ?: Int.MAX_VALUE) <= maxMinutes }
            .sortedBy { it.due ?: LocalDate.MAX }
            .toList()

    fun nextStep(tasks: List<TaskItem>, skipped: Set<String> = emptySet(), maxMinutes: Int? = null): TaskItem? =
        ranked(tasks, skipped, maxMinutes).firstOrNull()

    /** The tasks after the next step: 2 normally, 3 on a high-energy day. */
    fun topTasks(tasks: List<TaskItem>, count: Int, skipped: Set<String> = emptySet(), maxMinutes: Int? = null): List<TaskItem> =
        ranked(tasks, skipped, maxMinutes).drop(1).take(count)

    /** The "Tasks due" pill: open tasks due today or earlier. */
    fun dueCount(tasks: List<TaskItem>, today: LocalDate): Int = tasks.count { it.due != null && !it.due.isAfter(today) }
}
