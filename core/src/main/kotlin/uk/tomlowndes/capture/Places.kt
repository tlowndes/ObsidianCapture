package uk.tomlowndes.capture

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

/**
 * Where an element lives (where-things-live-v1): switched off, a Hangar tile only, or a Hangar tile plus its usual
 * spot in the main app. [MAIN] is for elements that have no Hangar page yet: on, in the main app only.
 */
enum class Lives(val label: String) { OFF("Off"), HANGAR("Hangar"), BOTH("Both"), MAIN("Main") }

/**
 * Everything that can be switched on or off, and moved into Hangar (where-things-live-v1). An element's spot in the
 * main app is its Deck [card], a Tasks [view], or (for a plain Hangar tool) a tile in the Deck's More row.
 * [tool] is its Hangar tile; elements without one stay in the main app and only switch on or off.
 */
enum class Element(
    val id: String, val label: String, val icon: String, val group: String,
    val tool: HangarTool? = null, val card: HomeCard? = null, val view: String? = null,
) {
    SPEND("spend", "Spent this month", "🧾", "Money", card = HomeCard.SPEND),

    CHORES("chores", "Home chores", "🏠", "Home", HangarTool.HOME, HomeCard.CHORES),
    RECIPES("recipes", "Recipes", "🍳", "Home", card = HomeCard.RECIPES),
    ERRANDS("errands", "Errands", "📍", "Home", HangarTool.ERRANDS),
    LENT_OUT("lent", "Lent Out", "🤝", "Home", HangarTool.LENT_OUT),

    NEXT_STEP("next", "Next step", "◎", "Day", card = HomeCard.NEXT_STEP),
    BRIEF("brief", "Daily Brief", "☀", "Day", HangarTool.BRIEF, HomeCard.BRIEF),
    WEATHER("weather", "Weather & travel", "☁", "Day", card = HomeCard.WEATHER),
    TODAY("today", "Today's calendar", "📅", "Day", card = HomeCard.TODAY),
    TOP_TASKS("top", "Top tasks", "✓", "Day", card = HomeCard.TOP_TASKS),
    UPCOMING("upcoming", "Later", "📆", "Day", view = "UPCOMING"),
    PLAN("plan", "Plan today · Shut down", "☑", "Day", HangarTool.PLAN, HomeCard.PLAN),
    STUCK("stuck", "Stuck? Pick one.", "⚑", "Day", card = HomeCard.STUCK),
    MOOD("mood", "Mood at night", "☾", "Day", card = HomeCard.MOOD),
    JOURNAL("journal", "Journal check-in", "📓", "Day", card = HomeCard.HIGHLIGHTS),

    PROJECTS("projects", "Projects", "▣", "Work and learning", HangarTool.PROJECTS),
    READ_LATER("read", "Read it later", "📖", "Work and learning", card = HomeCard.READ_LATER),
    READING("reading", "From your reading", "❝", "Work and learning", card = HomeCard.READING),

    PRINT("print", "Print", "🖨", "Tools", HangarTool.PRINT),
    DID_I("didi", "Did I?", "✓", "Tools", HangarTool.DID_I),
    LAUNCH_PAD("launch", "Launch Pad", "↗", "Tools", HangarTool.LAUNCH_PAD),
    NIGHT_PAD("night", "Night Pad", "☾", "Tools", HangarTool.NIGHT_PAD),
    HEADS_UP("heads", "Heads Up", "◔", "Tools", HangarTool.HEADS_UP),
    COOL_OFF("cool", "Cool-off", "❄", "Tools", HangarTool.COOL_OFF),
    REFILL("refill", "Refill", "✚", "Tools", HangarTool.REFILL),
    RECEIPT_QUEST("quest", "Receipt Quest", "★", "Tools", HangarTool.RECEIPT_QUEST),
    DRINKS("drinks", "Drinks", "🥤", "Tools", HangarTool.DRINKS),
    DAY_RECEIPT("receipt", "Day Receipt", "🧾", "Tools", HangarTool.DAY_RECEIPT),
    NOTEBOOK("notebook", "Notebook guide", "📓", "Tools", HangarTool.NOTEBOOK),
    SORT_NOTES("sort", "Sort notes", "⇅", "Tools", HangarTool.SORT_NOTES),
    RAIL("rail", "Ticket Rail", "▤", "Day", HangarTool.TICKET_RAIL, HomeCard.RAIL);

    /** True when it can be a Hangar tile. Next step and the rest without a page of their own can't (yet). */
    val hangarOk get() = tool != null

    /** Where it shows in the main app when it's there, for the row's second line. */
    val mainSpot: String get() = when {
        this == CHORES -> "Deck's Tools group, plus a row when a chore is due"
        this == RECIPES -> "Vault shortcut"
        this == NEXT_STEP -> "Always on the Deck"
        view != null -> "Tasks view"
        card != null && card in TILE_CARDS -> "More tile"
        card != null && card in PHONE_AS_TILE -> "Windows Deck card"
        card != null -> "Deck card"
        else -> "Deck's Tools group"
    }

    /** What it can be set to, in the order the sheet shows them (settings-cleanup-v1): Off, Hangar, Hangar + Deck. */
    val choices: List<Lives> get() = if (hangarOk) listOf(Lives.OFF, Lives.HANGAR, Lives.BOTH) else listOf(Lives.OFF, Lives.MAIN)

    /** One or two words for where it shows in the main app, for the row's label ("Deck", "Tasks", "Deck + Tasks"). */
    val mainShort: String get() = when {
        this == RECIPES -> "Vault"
        view != null -> "Tasks"
        card != null && card in TILE_CARDS -> "More"
        card != null && card in PHONE_AS_TILE -> "Windows Deck"
        else -> "Deck"
    }

    /** True when its place on the Deck is a tile in the phone's Tools group (deck-tools-v1), not a card of its own. */
    val deckTile: Boolean get() = this == CHORES || (tool != null && card == null && view == null)

    /** What Hangar + Deck adds, as a sentence for the sheet. */
    val bothWords: String get() = when {
        this == RAIL -> "Also at the top of the Deck."
        deckTile -> "Also in the $mainSpot."
        else -> "Also on the Deck."
    }

    /** The one coloured word on a row (settings-cleanup-v1): "Off", "Hangar", "Hangar + Deck", or "On". */
    fun pill(p: Lives): String = when (p) {
        Lives.OFF -> "Off"
        Lives.HANGAR -> "Hangar"
        Lives.BOTH -> "Hangar + $mainShort"
        Lives.MAIN -> if (this == NEXT_STEP) "Always on" else "On"
    }

    companion object {
        val GROUPS = listOf("Money", "Home", "Day", "Work and learning", "Tools")
        fun byId(id: String) = values().firstOrNull { it.id == id.trim() }
        fun forTool(t: HangarTool) = values().firstOrNull { it.tool == t }
        /** HomeCards that show as tiles in the Deck's More row rather than cards. */
        val TILE_CARDS = setOf(HomeCard.PEOPLE, HomeCard.LEARN, HomeCard.HIGHLIGHTS)
        /**
         * Cards the phone Deck no longer draws (they moved to Hangar in hangar-dock-v2) but Windows still does, so
         * Both adds their Windows Deck card.
         */
        val PHONE_AS_TILE = setOf(HomeCard.HABITS, HomeCard.JOBS, HomeCard.PROJECTS, HomeCard.INBOX, HomeCard.READ_LATER)
    }
}

/**
 * What decides where every element lives: the Deck layout (cards on or off), the Hangar list, the Hangar tools shown
 * as More tiles, and the Tasks views switched off. All of it sits in `capture-config.json`, so the phone and Windows
 * read the same thing.
 */
data class PlaceState(
    val layout: DeckLayout = DeckLayout(),
    val hangar: List<HangarTool> = emptyList(),
    val tiles: List<HangarTool> = listOf(HangarTool.TICKET_RAIL),
    val viewsOff: Set<String> = emptySet(),
) {
    private fun inMain(e: Element): Boolean = when {
        e.card != null -> e.card !in layout.hidden
        e.view != null -> e.view !in viewsOff
        e.tool != null -> e.tool in tiles
        else -> false
    }

    fun place(e: Element): Lives {
        val main = inMain(e)
        if (!e.hangarOk) return if (main) Lives.MAIN else Lives.OFF
        val inHangar = e.tool in hangar
        return when {
            inHangar && main -> Lives.BOTH
            inHangar -> Lives.HANGAR
            // On in the main app but not in Hangar: only before the first move (see [Places.migrated]).
            main -> Lives.BOTH
            else -> Lives.OFF
        }
    }

    fun on(e: Element) = place(e) != Lives.OFF

    /** The tools in the Deck's Tools group, in the order they were added (deck-tools-v1). Ticket Rail has its own row. */
    fun deckTools(): List<HangarTool> {
        val home = HangarTool.HOME.takeIf { HomeCard.CHORES !in layout.hidden }
        return (tiles + listOfNotNull(home)).distinct().filter { t -> Element.forTool(t)?.let { it.deckTile && place(it) == Lives.BOTH } == true }
    }

    /** The Deck's tools that have a full card (deck-cards-v1). */
    fun cardTools(): List<HangarTool> = deckTools().let { on -> layout.toolCards.filter { it in on } }

    /** The Deck's tools that are small tiles in its Tools group: every one without a card. */
    fun tileTools(): List<HangarTool> = deckTools() - layout.toolCards.toSet()

    /** Gives [t] its own card, switching it to Hangar + Deck if it wasn't. Its place in the order comes from [DeckItem.inOrder]. */
    fun withCard(t: HangarTool): PlaceState {
        val s = copy(layout = layout.copy(toolCards = (layout.toolCards + t).distinct()))
        return Element.forTool(t)?.let { s.with(it, Lives.BOTH) } ?: s
    }

    /** Brings [b] back onto the Deck, switching its parts on too when all of them are off. */
    fun withBlock(b: DeckBlock): PlaceState = copy(layout = layout.copy(
        hiddenBlocks = layout.hiddenBlocks - b, hidden = if (b.shown(layout.hidden)) layout.hidden else layout.hidden - b.cards.toSet(),
    ))

    /** Hides [b] from the phone Deck. Nothing in it changes. */
    fun withoutBlock(b: DeckBlock): PlaceState = copy(layout = layout.copy(hiddenBlocks = layout.hiddenBlocks + b))

    /** Turns [t]'s card back into a small tile. */
    fun withoutCard(t: HangarTool): PlaceState = copy(layout = layout.copy(toolCards = layout.toolCards - t, blocks = layout.blocks - DeckItem(tool = t)))

    /** True when [e] is switched on but Arrange the Deck has hidden the section it sits in. */
    fun tucked(e: Element): Boolean = main(e) && when {
        e.tool != null && e.tool in tileTools() -> DeckBlock.TOOLS in layout.hiddenBlocks
        e.tool != null && e.tool in layout.toolCards -> false
        else -> e.card != null && layout.hiddenBlocks.any { e.card in it.cards }
    }

    /** True when the element shows in the main app (its card, Tasks view or More tile). */
    fun main(e: Element) = place(e).let { it == Lives.BOTH || it == Lives.MAIN }

    /** Moves [e] to [p]. A Hangar tile that comes back goes on the end of Hangar; one that goes keeps the others' order. */
    fun with(e: Element, p: Lives): PlaceState {
        val toMain = p == Lives.BOTH || p == Lives.MAIN
        val toHangar = (p == Lives.HANGAR || p == Lives.BOTH) && e.hangarOk
        var s = this
        e.card?.let { c ->
            val hidden = if (toMain) s.layout.hidden - c else s.layout.hidden + c
            // Switching something on here also brings back its section if Arrange the Deck had hidden it.
            val blocks = if (toMain) s.layout.hiddenBlocks.filter { c !in it.cards }.toSet() else s.layout.hiddenBlocks
            s = s.copy(layout = s.layout.copy(hidden = hidden, hiddenBlocks = blocks))
        }
        e.view?.let { v -> s = s.copy(viewsOff = if (toMain) s.viewsOff - v else s.viewsOff + v) }
        e.tool?.let { t ->
            s = s.copy(hangar = if (toHangar) Hangar.add(s.hangar, t) else s.hangar - t)
            // A plain tool's main-app spot is a tile in the Deck's Tools group; a tool with a card keeps its tile list as it was.
            if (e.card == null && e.view == null) s = s.copy(tiles = if (toMain) Hangar.add(s.tiles, t) else s.tiles - t)
            else if (!toHangar && !toMain) s = s.copy(tiles = s.tiles - t)
            if (toMain && t in s.tileTools()) s = s.copy(layout = s.layout.copy(hiddenBlocks = s.layout.hiddenBlocks - DeckBlock.TOOLS))
        }
        return s
    }

    /** Counts for the filter chips: everything, on, in Hangar, off. */
    fun counts(): IntArray {
        val all = Element.values()
        return intArrayOf(all.size, all.count { on(it) }, all.count { place(it).let { p -> p == Lives.HANGAR || p == Lives.BOTH } }, all.count { !on(it) })
    }
}

object Places {
    /**
     * The one-off move when this arrives (where-things-live-v1): every element that is on in the main app and can be
     * a Hangar tile gets its tile too (so nothing that was on is lost). Nothing is switched off.
     */
    fun migrated(s: PlaceState): PlaceState {
        var out = s
        Element.values().filter { it.hangarOk && it.tool !in s.hangar && out.main(it) }.forEach { e -> out = out.copy(hangar = out.hangar + e.tool!!) }
        return out
    }

    /** The five tools Hangar keeps after the cut (declutter-v1), in this order. */
    val KEPT = listOf(HangarTool.LAUNCH_PAD, HangarTool.HEADS_UP, HangarTool.PLAN, HangarTool.DID_I, HangarTool.ERRANDS)

    /** The tools the cut takes out of Hangar and sets Off (declutter-v1). They stay in Settings › What's on screen. */
    val CUT = listOf(
        HangarTool.BRIEF, HangarTool.NIGHT_PAD,
        HangarTool.COOL_OFF, HangarTool.REFILL,
    )

    /**
     * Tools that leave Hangar but keep their place in the main app, because that is where they now live: Home chores
     * (Tasks › Chores), Projects and Jobs (Vault). They are not set Off.
     */
    val MOVED_OUT = listOf(HangarTool.HOME)

    /**
     * The one-off Hangar cut (declutter-v1): Hangar is down to [KEPT]; the [CUT] tools are Off and the [MOVED_OUT] ones
     * only leave Hangar. Nothing is deleted, and each can be put back in Settings › What's on screen. More stops
     * repeating Hangar. Ticket Rail has left Hangar for its Deck card and the Rail view in Tasks.
     */
    fun decluttered(s: PlaceState): PlaceState {
        var out = s
        CUT.forEach { t -> Element.forTool(t)?.let { e -> out = out.with(e, Lives.OFF) } }
        val gone = CUT + MOVED_OUT + KEPT + HangarTool.TICKET_RAIL
        return out.copy(hangar = KEPT, tiles = out.tiles.filter { it !in gone })
    }

    // ---- capture-config.json ----

    private const val TILES = "deckTiles"
    private const val VIEWS_OFF = "viewsOff"
    private const val MOVED = "placesMoved"
    private const val CUT_DONE = "hangarCut"
    private const val HANGAR_AT = "hangarAt"
    private const val NOTEBOOK_ADDED = "notebookAdded"
    private const val PRINT_ADDED = "printAdded"
    private const val PROJECTS_ADDED = "projectsAdded"
    private const val LENT_ADDED = "lentAdded"
    private const val BRIEF_BACK = "briefBack"

    private fun parse(json: String?): JSONObject =
        json?.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()

    /** More tiles as saved in the vault ("rail,didi"), or null before any device saved them. */
    fun tiles(json: String?): List<HangarTool>? = parse(json).optString(TILES, "").takeIf { parse(json).has(TILES) }?.let { s ->
        s.split(",").mapNotNull { HangarTool.byId(it) }
    }

    fun viewsOff(json: String?): Set<String> = parse(json).optJSONArray(VIEWS_OFF)?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }.toSet() } ?: emptySet()

    fun moved(json: String?): Boolean = parse(json).optBoolean(MOVED, false)

    /** True once Notebook has been put in Hangar (see [withNotebook]) for this vault. */
    fun notebookAdded(json: String?): Boolean = parse(json).optBoolean(NOTEBOOK_ADDED, false)

    /** The paper planner arrives (paper-planner-v1): Notebook goes on the end of Hangar, once. Taking it out later sticks. */
    fun withNotebook(s: PlaceState): PlaceState = s.copy(hangar = Hangar.add(s.hangar, HangarTool.NOTEBOOK))

    /** True once Print and Drinks have been put on the Deck (see [withPrint]) for this vault. */
    fun printAdded(json: String?): Boolean = parse(json).optBoolean(PRINT_ADDED, false)

    /** The Print section arrives (print-tile-v1): Print and Drinks start on Hangar + Deck, once. Moving them later sticks. */
    fun withPrint(s: PlaceState): PlaceState = listOf(HangarTool.PRINT, HangarTool.DRINKS).let { new ->
        s.copy(hangar = (s.hangar + new).distinct(), tiles = (new + s.tiles).distinct())
    }

    /** True once Projects has been put on Hangar and the Deck (see [withProjects]) for this vault. */
    fun projectsAdded(json: String?): Boolean = parse(json).optBoolean(PROJECTS_ADDED, false)

    /** Projects arrives in Hangar and on the Deck as a full card, once. Turning it into a tile or taking it off later sticks. */
    fun withProjects(s: PlaceState): PlaceState = s.copy(
        hangar = (s.hangar + HangarTool.PROJECTS).distinct(),
        tiles = (listOf(HangarTool.PROJECTS) + s.tiles).distinct(),
        layout = s.layout.copy(toolCards = (s.layout.toolCards + HangarTool.PROJECTS).distinct()),
    )

    /** True once Lent Out has been put in Hangar (see [withLentOut]) for this vault. */
    fun lentAdded(json: String?): Boolean = parse(json).optBoolean(LENT_ADDED, false)

    /** Lent Out arrives in Hangar only, once (lent-out-tile-v1). Its Deck card waits for Arrange the Deck. Taking it out later sticks. */
    fun withLentOut(s: PlaceState): PlaceState = s.copy(hangar = Hangar.add(s.hangar, HangarTool.LENT_OUT))

    /** True once Daily Brief has been switched back on (see [withBrief]) for this vault. */
    fun briefBack(json: String?): Boolean = parse(json).optBoolean(BRIEF_BACK, false)

    /** Daily Brief comes back after the cut switched it off: its Deck card and Hangar tile, once. Off again later sticks. */
    fun withBrief(s: PlaceState): PlaceState = s.with(Element.BRIEF, Lives.BOTH)

    /** True once the Hangar cut (see [decluttered]) has been made for this vault. */
    fun cut(json: String?): Boolean = parse(json).optBoolean(CUT_DONE, false)

    /** When the Hangar list was last changed (epoch millis) by whichever device saved it; 0 when never stamped. */
    fun hangarAt(json: String?): Long = parse(json).optLong(HANGAR_AT, 0L)

    /** Reads the whole state from [json]. [phoneHangar]/[phoneTiles] fill in what the vault doesn't have yet. */
    fun state(json: String?, phoneHangar: List<HangarTool>? = null, phoneTiles: List<HangarTool>? = null): PlaceState = PlaceState(
        layout = DeckConfig.layout(json),
        hangar = Hangar.parse(DeckConfig.hangar(json)) ?: phoneHangar ?: emptyList(),
        tiles = tiles(json) ?: phoneTiles ?: listOf(HangarTool.TICKET_RAIL),
        viewsOff = viewsOff(json),
    )

    fun save(v: Vault, s: PlaceState, at: Long = System.currentTimeMillis(), cut: Boolean = false, notebook: Boolean = false, print: Boolean = false, brief: Boolean = false, projects: Boolean = false, lent: Boolean = false) {
        val path = DeckConfig.PATH
        if (v.entry(path) == null) {
            v.mkdirs(parentOf(path))
            v.create(parentOf(path), nameOf(path).removeSuffix(".json"), "json")
        }
        VaultIo.write(v, path, withState(v.read(path), s, at, cut = cut, notebook = notebook, print = print, brief = brief, projects = projects, lent = lent))
    }

    /** [json] with [s] written in, other keys kept. [at] stamps the Hangar list so the other device takes it. */
    fun withState(json: String?, s: PlaceState, at: Long, moved: Boolean = true, cut: Boolean = false, notebook: Boolean = false, print: Boolean = false, brief: Boolean = false, projects: Boolean = false, lent: Boolean = false): String {
        val laid = DeckConfig.withHiddenBlocks(DeckConfig.withLayout(json, s.layout), s.layout.hiddenBlocks)
        // Which tools are cards is Arrange the Deck's to save; Projects arriving is the one time it's set from here.
        val o = JSONObject(if (projects) DeckConfig.withToolCards(laid, s.layout.toolCards) else laid)
        o.put("hangar", Hangar.format(s.hangar))
        o.put(HANGAR_AT, at)
        o.put(TILES, Hangar.format(s.tiles))
        o.put(VIEWS_OFF, JSONArray(s.viewsOff.sorted()))
        if (moved) o.put(MOVED, true)
        if (cut) o.put(CUT_DONE, true)
        if (notebook) o.put(NOTEBOOK_ADDED, true)
        if (print) o.put(PRINT_ADDED, true)
        if (brief) o.put(BRIEF_BACK, true)
        if (projects) o.put(PROJECTS_ADDED, true)
        if (lent) o.put(LENT_ADDED, true)
        return o.toString(2)
    }

    fun load(v: Vault, phoneHangar: List<HangarTool>? = null, phoneTiles: List<HangarTool>? = null): PlaceState =
        state(v.read(DeckConfig.PATH), phoneHangar, phoneTiles)

    /**
     * Which Hangar list wins when the phone's meets the vault's. A list stamped later than the phone's own last change
     * was set on the other device, so it's taken as it is (tools added or removed there too). Otherwise the older rule
     * stands: the vault's order when the tools match, the phone's list when they don't.
     */
    fun synced(phone: List<HangarTool>, phoneAt: Long, vault: List<HangarTool>?, vaultAt: Long): List<HangarTool> =
        if (vault != null && vaultAt > phoneAt) vault else Hangar.merged(phone, vault)
}
