package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

class PlacesTest {
    private val today = LocalDate.of(2026, 11, 24)
    private fun task(line: String) = TaskNote.parse(line)!!

    private val start = PlaceState(
        layout = DeckLayout(defaultCardOrder(), setOf(HomeCard.SPEND, HomeCard.MOOD)),
        hangar = listOf(HangarTool.DID_I, HangarTool.HOME, HangarTool.ERRANDS),
        tiles = listOf(HangarTool.COOL_OFF),
    )

    @Test fun `places come from the cards, Hangar and More tiles`() {
        assertEquals(Lives.BOTH, start.place(Element.CHORES)) // card on and Home in Hangar
        assertEquals(Lives.HANGAR, start.place(Element.DID_I)) // in Hangar, not a More tile
        assertEquals(Lives.BOTH, start.place(Element.COOL_OFF)) // a More tile, not in Hangar until the move
        assertEquals(Lives.OFF, start.place(Element.REFILL))
        assertEquals(Lives.MAIN, start.place(Element.NEXT_STEP))
        assertEquals(Lives.OFF, start.place(Element.MOOD))
        assertEquals(Lives.MAIN, start.place(Element.UPCOMING))
    }

    @Test fun `both and off for a plain tool use the Deck tools`() {
        val both = start.with(Element.DID_I, Lives.BOTH)
        assertTrue(HangarTool.DID_I in both.tiles)
        assertEquals(Lives.BOTH, both.place(Element.DID_I))
        val off = both.with(Element.DID_I, Lives.OFF)
        assertFalse(HangarTool.DID_I in off.hangar)
        assertFalse(HangarTool.DID_I in off.tiles)
        assertEquals(Lives.OFF, off.place(Element.DID_I))
    }

    /** The 13 tools Tom picked to keep (deck-tools-v1), and Print. */
    private val kept = listOf(
        Element.LAUNCH_PAD, Element.HEADS_UP, Element.DID_I, Element.ERRANDS, Element.NOTEBOOK, Element.SORT_NOTES, Element.NIGHT_PAD,
        Element.RECEIPT_QUEST, Element.CHORES, Element.COOL_OFF, Element.DRINKS, Element.RAIL, Element.DAY_RECEIPT,
        Element.PRINT,
    )

    @Test fun `every kept tool can be Hangar + Deck, and the choice is saved`() {
        val none = PlaceState(DeckLayout(defaultCardOrder(), setOf(HomeCard.CHORES, HomeCard.RAIL)), emptyList(), emptyList())
        kept.forEach { e ->
            assertEquals(e.id, listOf(Lives.OFF, Lives.HANGAR, Lives.BOTH), e.choices)
            assertEquals(e.id, "Hangar + Deck", e.pill(Lives.BOTH))
            val both = Places.state(Places.withState(null, none.with(e, Lives.BOTH), 1L))
            assertEquals(e.id, Lives.BOTH, both.place(e))
            assertTrue(e.id, e.tool in both.hangar)
            // Ticket Rail has its own row at the top; the rest are tiles in the Tools group.
            assertEquals(e.id, if (e == Element.RAIL) emptyList<HangarTool>() else listOf(e.tool), both.deckTools())
            val hangar = Places.state(Places.withState(null, both.with(e, Lives.HANGAR), 2L))
            assertEquals(e.id, Lives.HANGAR, hangar.place(e))
            assertTrue(e.id, hangar.deckTools().isEmpty())
        }
    }

    @Test fun `no plain tool is on the Deck until it is picked`() {
        val s = PlaceState(DeckLayout(defaultCardOrder(), setOf(HomeCard.CHORES)), kept.mapNotNull { it.tool })
        assertTrue(s.deckTools().isEmpty())
    }

    @Test fun `Upcoming switches its Tasks view`() {
        val off = start.with(Element.UPCOMING, Lives.OFF)
        assertTrue("UPCOMING" in off.viewsOff)
        assertEquals(Lives.MAIN, off.with(Element.UPCOMING, Lives.MAIN).place(Element.UPCOMING))
    }

    @Test fun `state round trips through capture-config json and keeps other keys`() {
        val s = start.with(Element.ERRANDS, Lives.HANGAR).with(Element.UPCOMING, Lives.OFF)
        val json = Places.withState("""{"plannedOn":"2026-11-24"}""", s, 42L)
        val back = Places.state(json)
        assertEquals(s.hangar, back.hangar)
        assertEquals(s.tiles, back.tiles)
        assertEquals(s.viewsOff, back.viewsOff)
        assertEquals(s.layout.hidden, back.layout.hidden)
        assertEquals(42L, Places.hangarAt(json))
        assertTrue(Places.moved(json))
        assertEquals("2026-11-24", DeckConfig.dayDone(json).plannedOn)
    }

    @Test fun `a newer Hangar list from the other device wins, even with different tools`() {
        val phone = listOf(HangarTool.DID_I, HangarTool.ERRANDS)
        val vault = listOf(HangarTool.ERRANDS)
        assertEquals(vault, Places.synced(phone, 10L, vault, 20L))
        assertEquals(phone, Places.synced(phone, 30L, vault, 20L))
    }

    @Test fun `settings clean-up gives each element plain choices and one word`() {
        assertEquals(listOf(Lives.OFF, Lives.MAIN), Element.WEATHER.choices)
        assertEquals("Hangar + Deck", Element.BRIEF.pill(Lives.BOTH))
        assertEquals("On", Element.WEATHER.pill(Lives.MAIN))
        assertEquals("Always on", Element.NEXT_STEP.pill(Lives.MAIN))
    }

    @Test fun `the Hangar cut leaves five tools and sets the cut ones Off`() {
        val before = PlaceState(
            layout = DeckLayout(defaultCardOrder(), emptySet()),
            hangar = listOf(HangarTool.DID_I, HangarTool.HOME, HangarTool.BRIEF, HangarTool.NIGHT_PAD, HangarTool.REFILL, HangarTool.ERRANDS),
            tiles = listOf(HangarTool.TICKET_RAIL, HangarTool.LAUNCH_PAD, HangarTool.COOL_OFF, HangarTool.NOTEBOOK),
        )
        val s = Places.decluttered(before)
        assertEquals(Places.KEPT, s.hangar)
        assertEquals(Lives.OFF, s.place(Element.BRIEF))
        assertEquals(Lives.OFF, s.place(Element.NIGHT_PAD))
        assertEquals(Lives.OFF, s.place(Element.REFILL))
        assertEquals(Lives.OFF, s.place(Element.COOL_OFF))
        assertTrue(HomeCard.BRIEF in s.layout.hidden)
        // More stops repeating Hangar; a tool that isn't in Hangar or cut stays a tile.
        assertEquals(listOf(HangarTool.NOTEBOOK), s.tiles)
    }

    @Test fun `the cut flag is saved and kept`() {
        val json = Places.withState(null, PlaceState(), 1L, cut = true)
        assertTrue(Places.cut(json))
        assertTrue(Places.cut(Places.withState(json, PlaceState(), 2L)))
        assertFalse(Places.cut(Places.withState(null, PlaceState(), 1L)))
    }

    @Test fun `Notebook joins the end of Hangar once and the flag sticks`() {
        val s = Places.withNotebook(PlaceState(hangar = Places.KEPT))
        assertEquals(Places.KEPT + HangarTool.NOTEBOOK, s.hangar)
        assertEquals(s.hangar, Places.withNotebook(s).hangar)
        assertTrue(s.on(Element.NOTEBOOK))
        val json = Places.withState(null, s, 1L, notebook = true)
        assertTrue(Places.notebookAdded(json))
        assertTrue(Places.notebookAdded(Places.withState(json, PlaceState(), 2L)))
        assertFalse(Places.notebookAdded(Places.withState(null, PlaceState(), 1L)))
    }

    @Test fun `Print and Drinks start on the Deck once, and what was there stays`() {
        val s = Places.withPrint(PlaceState(hangar = listOf(HangarTool.DRINKS, HangarTool.ERRANDS), tiles = listOf(HangarTool.ERRANDS, HangarTool.TICKET_RAIL)))
        assertEquals(listOf(HangarTool.DRINKS, HangarTool.ERRANDS, HangarTool.PRINT), s.hangar)
        assertEquals(Lives.BOTH, s.place(Element.PRINT))
        assertEquals(Lives.BOTH, s.place(Element.DRINKS))
        assertEquals(listOf(HangarTool.PRINT, HangarTool.DRINKS, HangarTool.ERRANDS), s.deckTools() - HangarTool.HOME)
        val json = Places.withState(null, s, 1L, print = true)
        assertTrue(Places.printAdded(json))
        assertTrue(Places.printAdded(Places.withState(json, s.with(Element.DRINKS, Lives.HANGAR), 2L)))
        assertFalse(Places.printAdded(Places.withState(null, s, 1L)))
    }

    @Test fun `Projects arrives as a Deck card once, keeps Drinks and the order, and stays off once removed`() {
        val order = listOf(DeckItem(DeckBlock.NOW), DeckItem(tool = HangarTool.DRINKS), DeckItem(DeckBlock.WEATHER))
        val on = PlaceState(hangar = listOf(HangarTool.DRINKS), tiles = listOf(HangarTool.DRINKS))
        fun arrive(json: String?) = Places.withState(json, Places.withProjects(Places.state(json)), 2L, projects = true)
        // A vault from before the card list existed, one with a saved order, and one where every card was taken off.
        val old = Places.withState(null, on, 1L)
        assertEquals(listOf(HangarTool.DRINKS, HangarTool.PROJECTS), Places.state(arrive(old)).cardTools())
        val saved = arrive(DeckConfig.withBlocks(old, order, listOf(HangarTool.DRINKS)))
        assertEquals(listOf(HangarTool.DRINKS, HangarTool.PROJECTS), Places.state(saved).cardTools())
        assertEquals(order, Places.state(saved).layout.blocks)
        assertEquals(listOf(HangarTool.PROJECTS), Places.state(arrive(DeckConfig.withBlocks(old, order, emptyList()))).cardTools())
        assertTrue(Places.projectsAdded(saved))
        // A small tile again, from Arrange the Deck; then Off, from What's on screen. Later saves leave both alone.
        val tile = Places.state(saved).withoutCard(HangarTool.PROJECTS)
        val small = DeckConfig.withBlocks(saved, tile.layout.blocks, tile.layout.toolCards)
        assertEquals(listOf(HangarTool.DRINKS), Places.state(small).cardTools())
        assertTrue(HangarTool.PROJECTS in Places.state(small).tileTools())
        val off = Places.withState(small, Places.state(small).with(Element.PROJECTS, Lives.OFF), 3L)
        assertFalse(HangarTool.PROJECTS in Places.state(off).deckTools())
        assertTrue(Places.projectsAdded(off))
    }

    @Test fun `Lent Out arrives in Hangar only, once, and its card waits to be added`() {
        val before = PlaceState(hangar = listOf(HangarTool.DRINKS), tiles = listOf(HangarTool.DRINKS))
        val json = Places.withState(Places.withState(null, before, 1L), Places.withLentOut(before), 2L, lent = true)
        val s = Places.state(json)
        assertTrue(Places.lentAdded(json))
        assertEquals(listOf(HangarTool.DRINKS, HangarTool.LENT_OUT), s.hangar)
        assertEquals(Lives.HANGAR, s.place(Element.LENT_OUT))
        assertEquals(listOf(HangarTool.DRINKS), s.cardTools())
        assertEquals(listOf(HangarTool.DRINKS, HangarTool.LENT_OUT), s.withCard(HangarTool.LENT_OUT).cardTools())
        assertTrue(Places.lentAdded(Places.withState(json, s.with(Element.LENT_OUT, Lives.OFF), 3L)))
    }

    @Test fun `Daily Brief comes back once, and switching it off again sticks`() {
        val off = PlaceState(hangar = Places.KEPT).with(Element.BRIEF, Lives.OFF)
        val s = Places.withBrief(off)
        assertEquals(Lives.BOTH, s.place(Element.BRIEF))
        assertFalse(HomeCard.BRIEF in s.layout.hidden)
        val json = Places.withState(null, s, 1L, brief = true)
        val later = Places.withState(json, Places.state(json).with(Element.BRIEF, Lives.OFF), 2L)
        assertTrue(Places.briefBack(later))
        assertEquals(Lives.OFF, Places.state(later).place(Element.BRIEF))
    }

    @Test fun `notebook guide has four steps and the five marks`() {
        assertEquals(listOf(1, 2, 3, 4), NotebookGuide.DAY_STEPS.map { it.n })
        assertEquals(listOf("•", "○", "–", "★", "×"), NotebookGuide.KEY.map { it.mark })
        assertTrue(NotebookGuide.markdown().contains("## Key"))
    }

    @Test
    fun aToolIsACardOrATileNeverBoth() {
        val s = PlaceState(tiles = listOf(HangarTool.PRINT, HangarTool.DRINKS), hangar = listOf(HangarTool.PRINT, HangarTool.DRINKS))
        assertEquals(listOf(HangarTool.DRINKS), s.cardTools())
        assertEquals(listOf(HangarTool.PRINT), s.tileTools() - HangarTool.HOME)
        // Adding one that was off switches it on; taking the card away leaves a tile.
        val more = s.withCard(HangarTool.REFILL)
        assertEquals(Lives.BOTH, more.place(Element.REFILL))
        assertEquals(listOf(HangarTool.DRINKS, HangarTool.REFILL), more.cardTools())
        val less = more.withoutCard(HangarTool.REFILL)
        assertEquals(listOf(HangarTool.DRINKS), less.cardTools())
        assertTrue(HangarTool.REFILL in less.tileTools())
        // A card whose tool is switched off isn't on the Deck at all.
        assertTrue(s.with(Element.DRINKS, Lives.OFF).cardTools().isEmpty())
        // Home needs its chores back on.
        val home = PlaceState(layout = DeckLayout(hidden = setOf(HomeCard.CHORES))).withCard(HangarTool.HOME)
        assertTrue(HangarTool.HOME in home.cardTools())
    }

    @Test
    fun tickingShoppingTakesTheFirstMatchAndCanBePutBack() {
        val note = listOf("# Shopping list", "- [ ] Milk", "- [x] Eggs", "- [ ] Bin bags 👥", "- [ ] Milk")
        val done = Recipes.shoppingTicked(note, "Milk", true)
        assertEquals("- [x] Milk", done[1])
        assertEquals("- [ ] Milk", done[4])
        assertEquals(note, Recipes.shoppingTicked(done, "Milk", false))
        assertEquals("- [x] Bin bags 👥", Recipes.shoppingTicked(note, "Bin bags 👥", true)[3])
        assertEquals(note, Recipes.shoppingTicked(note, "Bread", true))
    }
}
