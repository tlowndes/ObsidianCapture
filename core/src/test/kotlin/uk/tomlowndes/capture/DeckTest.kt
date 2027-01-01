package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

class DeckTest {
    @get:Rule val tmp = TemporaryFolder()

    private val today = LocalDate.of(2026, 10, 25)
    private fun task(line: String) = TaskNote.parse(line)!!

    private val overdue = task("- [ ] #task Boiler service booked? 📅 2026-10-22")
    private val wol = task("- [ ] #task Setup WOL #learning ⏱ 25m 📅 2026-10-25")
    private val reply = task("- [ ] #task Reply to Sam ⏱ 5m 📅 2026-10-25")
    private val cv = task("- [ ] #task Tailor CV #jobs 📅 2026-10-27")
    private val undated = task("- [ ] #task Someday thing")
    private val all = listOf(cv, undated, wol, reply, overdue)

    @Test fun `next step is the earliest due, overdue first`() {
        assertEquals(overdue, Deck.nextStep(all))
    }

    @Test fun `Later skips a task until it is cleared`() {
        assertEquals(wol, Deck.nextStep(all, skipped = setOf(overdue.raw)))
    }

    @Test fun `top tasks come after the next step`() {
        assertEquals(listOf(wol, reply), Deck.topTasks(all, 2))
        assertEquals(listOf(wol, reply, cv), Deck.topTasks(all, 3))
    }

    @Test fun `with nothing dated left, next step is the first undated task`() {
        val later = task("- [ ] #task Another someday thing")
        assertEquals(undated, Deck.nextStep(listOf(undated, later)))
        assertEquals(later, Deck.nextStep(listOf(undated, later), skipped = setOf(undated.raw)))
        assertEquals(listOf(cv, undated), Deck.topTasks(all, 4).drop(2))
    }

    @Test fun `low energy keeps tasks of 15 minutes or less`() {
        assertEquals(reply, Deck.nextStep(all, maxMinutes = 15))
        assertEquals(emptyList<TaskItem>(), Deck.topTasks(all, 2, maxMinutes = 15))
    }

    @Test fun `minutes are read from the timer field`() {
        assertEquals(25, Deck.minutes(wol))
        assertNull(Deck.minutes(cv))
    }

    @Test fun `tasks due counts today and overdue`() {
        assertEquals(3, Deck.dueCount(all, today))
    }

    @Test fun `low energy moves Stuck to the top`() {
        val l = DeckLayout()
        assertEquals(HomeCard.STUCK, l.visible(lowEnergy = true).first())
        assertEquals(HomeCard.NEXT_STEP, l.visible(lowEnergy = false).first())
    }

    @Test fun `cards reorder and switch off`() {
        val l = DeckLayout().let { it.moved(it.order.indexOf(HomeCard.JOBS), 0) }.toggled(HomeCard.WEATHER)
        assertEquals(HomeCard.JOBS, l.order.first())
        assertEquals(HomeCard.values().size - QUIET_CARDS.size - QUIET_STILL.size - 1, l.onCount)
        assertEquals(false, HomeCard.WEATHER in l.visible(false))
    }

    @Test fun `layout round-trips through the config and keeps other keys`() {
        val l = DeckLayout().moved(0, 3).toggled(HomeCard.JOBS)
        val json = DeckConfig.withLayout("{\"reminders\":{\"morning\":\"08:00\"}}", l)
        assertEquals(l, DeckConfig.layout(json))
        assertEquals("08:00", org.json.JSONObject(json).getJSONObject("reminders").getString("morning"))
    }

    @Test fun `recipes stays off until a layout names it`() {
        val old = "{\"cards\":[\"NEXT_STEP\"],\"hiddenCards\":[]}"
        assertEquals(true, HomeCard.RECIPES in DeckConfig.layout(old).hidden)
        val on = DeckLayout().toggled(HomeCard.RECIPES)
        assertEquals(false, HomeCard.RECIPES in DeckConfig.layout(DeckConfig.withLayout("{}", on)).hidden)
    }

    @Test fun `a new install starts with the quiet cards off`() {
        val l = DeckConfig.layout(null)
        assertEquals(QUIET_CARDS + QUIET_STILL, l.hidden)
        assertEquals(false, DeckConfig.shouldAskQuietStill(null))
        assertEquals(true, HomeCard.NEXT_STEP in l.visible(false))
        assertEquals(false, HomeCard.JOBS in l.visible(false))
        assertEquals(false, DeckConfig.shouldAskQuiet(null))
    }

    @Test fun `a saved layout is asked once and keeps what it had`() {
        val json = "{\"cards\":[\"NEXT_STEP\",\"JOBS\",\"INBOX\"],\"hiddenCards\":[\"INBOX\"]}"
        val l = DeckConfig.layout(json)
        assertEquals(true, HomeCard.JOBS in l.visible(false))
        assertEquals(true, DeckConfig.shouldAskQuiet(json))
        val quiet = l.quieted(keep = setOf(HomeCard.JOBS))
        assertEquals(true, HomeCard.JOBS in quiet.visible(false))
        assertEquals(false, HomeCard.PROJECTS in quiet.visible(false))
        assertEquals(l.order, quiet.order)
        val answered = DeckConfig.withQuietAsked(DeckConfig.withLayout(json, quiet))
        assertEquals(false, DeckConfig.shouldAskQuiet(answered))
        assertEquals(quiet, DeckConfig.layout(answered))
    }

    @Test fun `the second round waits for the first, then is asked once`() {
        val json = "{\"cards\":[\"NEXT_STEP\",\"JOBS\",\"MOOD\"],\"hiddenCards\":[]}"
        assertEquals(false, DeckConfig.shouldAskQuietStill(json))
        val first = DeckConfig.withQuietAsked(DeckConfig.withLayout(json, DeckConfig.layout(json).quieted()))
        assertEquals(true, DeckConfig.shouldAskQuietStill(first))
        val still = DeckConfig.layout(first).quietedStill(keep = setOf(HomeCard.MOOD))
        assertEquals(true, HomeCard.MOOD in still.visible(false))
        assertEquals(false, HomeCard.MEALS in still.visible(false))
        assertEquals(emptyList<HomeCard>(), still.loudStill - HomeCard.MOOD)
    }

    @Test fun `a saved layout with every quiet card off is not asked`() {
        val json = DeckConfig.withLayout(null, DeckLayout())
        assertEquals(false, DeckConfig.shouldAskQuiet(json))
    }

    @Test fun `a missing or broken config gives the default layout`() {
        assertEquals(DeckLayout(), DeckConfig.layout(null))
        assertEquals(DeckLayout(), DeckConfig.layout("not json"))
    }

    @Test fun `a card added later is appended to a saved order`() {
        val json = "{\"cards\":[\"JOBS\",\"NEXT_STEP\"],\"hiddenCards\":[]}"
        val l = DeckConfig.layout(json)
        // The saved two keep their order; cards added since (v1.16's follow Jobs) slot in around them.
        assertEquals(listOf(HomeCard.JOBS, HomeCard.NEXT_STEP), l.order.filter { it == HomeCard.JOBS || it == HomeCard.NEXT_STEP })
        assertEquals(HomeCard.JOBS, l.order.first())
        assertEquals(HomeCard.values().size, l.order.size)
    }

    @Test fun `Habits added later lands under Top tasks in a saved order`() {
        val saved = DeckLayout().order.filter { it != HomeCard.HABITS }.reversed().map { "\"${it.name}\"" }
        val l = DeckConfig.layout("{\"cards\":[${saved.joinToString(",")}],\"hiddenCards\":[]}")
        assertEquals(HomeCard.HABITS, l.order[l.order.indexOf(HomeCard.TOP_TASKS) + 1])
        assertEquals(HomeCard.values().size, l.order.size)
    }

    @Test fun `layout is saved into the vault, creating the config`() {
        val v = FileVault(tmp.root)
        val l = DeckLayout().toggled(HomeCard.MOOD)
        DeckConfig.save(v, l)
        assertEquals(l, DeckConfig.load(v))
    }

    @Test fun `Plan today and Shut down done are shared through the config`() {
        val v = FileVault(tmp.root)
        DeckConfig.save(v, DeckLayout().toggled(HomeCard.MOOD))
        assertEquals(DayDone(), DeckConfig.loadDayDone(v))
        DeckConfig.markPlanned(v, today)
        DeckConfig.markShutDown(v, today)
        val d = DeckConfig.loadDayDone(v)
        assertEquals(true, d.planned(today))
        assertEquals(true, d.shutDown(today))
        assertEquals(false, d.planned(today.plusDays(1)))
        // Other keys are kept.
        assertEquals(DeckLayout().toggled(HomeCard.MOOD), DeckConfig.load(v))
    }

    @Test fun `an older day never overwrites a later one`() {
        val json = DeckConfig.withDone(null, "plannedOn", today)
        assertEquals(today.toString(), DeckConfig.dayDone(DeckConfig.withDone(json, "plannedOn", today.minusDays(1))).plannedOn)
        assertEquals(DayDone(), DeckConfig.dayDone("not json"))
    }

    @Test fun `dragging a card puts it before the card it was dropped on`() {
        val l = DeckLayout(listOf(HomeCard.NEXT_STEP, HomeCard.TODAY, HomeCard.WEATHER, HomeCard.TOP_TASKS), hidden = setOf(HomeCard.TODAY))
        assertEquals(listOf(HomeCard.WEATHER, HomeCard.NEXT_STEP, HomeCard.TODAY, HomeCard.TOP_TASKS), l.placed(HomeCard.WEATHER, HomeCard.NEXT_STEP).order)
        assertEquals(setOf(HomeCard.TODAY), l.placed(HomeCard.WEATHER, HomeCard.NEXT_STEP).hidden)
        assertEquals(l, l.placed(HomeCard.WEATHER, HomeCard.WEATHER))
    }

    @Test fun `dropping at the end of a column goes after its last card`() {
        val l = DeckLayout(listOf(HomeCard.NEXT_STEP, HomeCard.TODAY, HomeCard.WEATHER, HomeCard.TOP_TASKS))
        assertEquals(listOf(HomeCard.TODAY, HomeCard.NEXT_STEP, HomeCard.WEATHER, HomeCard.TOP_TASKS),
            l.placed(HomeCard.NEXT_STEP, null, listOf(HomeCard.TODAY)).order)
        assertEquals(listOf(HomeCard.TODAY, HomeCard.WEATHER, HomeCard.TOP_TASKS, HomeCard.NEXT_STEP),
            l.placed(HomeCard.NEXT_STEP, null, listOf(HomeCard.TOP_TASKS, HomeCard.WEATHER)).order)
        assertEquals(l, l.placed(HomeCard.NEXT_STEP, null, emptyList()))
    }

    private fun rows(vararg b: DeckBlock) = b.map { DeckItem(it) }
    private val drinks = DeckItem(tool = HangarTool.DRINKS)
    private val errands = DeckItem(tool = HangarTool.ERRANDS)

    /** The usual order on a new install: your day, what to do, Drinks, then the rest (deck-flow-v4). */
    private val usual = rows(DeckBlock.WEATHER, DeckBlock.BRIEF, DeckBlock.NOW, DeckBlock.UP_NEXT, DeckBlock.ALSO) + drinks +
        rows(DeckBlock.RAIL, DeckBlock.WORKLOG, DeckBlock.SPEND, DeckBlock.MORE, DeckBlock.TOOLS)

    @Test fun `the Deck starts with your day, then what to do, then the tools`() {
        assertEquals(usual, DeckItem.inOrder(DeckLayout()))
        // Projects is a slim row, so it goes before the bigger cards.
        val both = DeckItem.inOrder(DeckLayout(toolCards = listOf(HangarTool.DRINKS, HangarTool.PROJECTS)))
        assertEquals(listOf(DeckItem(tool = HangarTool.PROJECTS), drinks), both.subList(5, 7))
    }

    @Test fun `hiding a section is the phone's own and the switches stay as they were`() {
        val s = PlaceState(DeckLayout()).withoutBlock(DeckBlock.UP_NEXT).withoutBlock(DeckBlock.TOOLS)
        val json = DeckConfig.withBlocks("{\"reminders\":1}", s.layout.blocks, s.layout.toolCards, s.layout.hiddenBlocks)
        val l = DeckConfig.layout(json)
        assertEquals(setOf(DeckBlock.UP_NEXT, DeckBlock.TOOLS), l.hiddenBlocks)
        assertEquals(false, DeckBlock.UP_NEXT.shown(l))
        assertEquals(true, DeckBlock.ALSO.shown(l))
        assertEquals(false, HomeCard.TODAY in l.hidden)
        // Windows saving its own switches keeps it, and so does saving where things live.
        assertEquals(l.hiddenBlocks, DeckConfig.layout(DeckConfig.withLayout(json, DeckLayout())).hiddenBlocks)
        assertEquals(l.hiddenBlocks, Places.state(Places.withState(json, Places.state(json), 1L)).layout.hiddenBlocks)
        // Show brings it back; a section that was switched off gets its parts switched on.
        assertEquals(setOf(DeckBlock.TOOLS), PlaceState(l).withBlock(DeckBlock.UP_NEXT).layout.hiddenBlocks)
        assertEquals(true, DeckBlock.MORE.shown(PlaceState(l).withBlock(DeckBlock.MORE).layout))
        // What's on screen says which ones Arrange the Deck has hidden.
        assertEquals(true, PlaceState(l).tucked(Element.TODAY))
        val errands = PlaceState(l, hangar = listOf(HangarTool.ERRANDS)).with(Element.ERRANDS, Lives.BOTH)
        assertEquals(setOf(DeckBlock.UP_NEXT), errands.layout.hiddenBlocks)
        assertEquals(true, errands.withoutBlock(DeckBlock.TOOLS).tucked(Element.ERRANDS))
        assertEquals(l.hiddenBlocks, PlaceState(l).withCard(HangarTool.ERRANDS).layout.hiddenBlocks)
        // So does switching it on in What's on screen.
        assertEquals(setOf(DeckBlock.TOOLS), PlaceState(l).with(Element.TODAY, Lives.MAIN).layout.hiddenBlocks)
    }

    @Test fun `the new order arrives once and dragging after that sticks`() {
        val before = DeckConfig.withBlocks("{\"reminders\":1}", rows(DeckBlock.TOOLS, DeckBlock.WEATHER), listOf(HangarTool.DRINKS), setOf(DeckBlock.RAIL))
        assertEquals(false, DeckConfig.flowed(before))
        val json = DeckConfig.withFlow(before)
        assertEquals(true, DeckConfig.flowed(json))
        assertEquals(usual, DeckItem.inOrder(DeckConfig.layout(json)))
        assertEquals(setOf(DeckBlock.RAIL), DeckConfig.layout(json).hiddenBlocks)
        val mine = rows(DeckBlock.TOOLS) + (usual - DeckItem(DeckBlock.TOOLS))
        val dragged = DeckConfig.withBlocks(json, mine, listOf(HangarTool.DRINKS))
        assertEquals(true, DeckConfig.flowed(dragged))
        assertEquals(mine, DeckItem.inOrder(DeckConfig.layout(dragged)))
    }

    @Test fun `arranging moves a section and hidden ones keep their places`() {
        val order = rows(*DeckBlock.values())
        val shown = order.filter { it.block!!.shown(setOf(HomeCard.WORKLOG, HomeCard.SPEND)) }
        assertEquals(false, DeckItem(DeckBlock.WORKLOG) in shown)
        val up = DeckItem.moved(order, shown, shown.indexOf(DeckItem(DeckBlock.TOOLS)), 1)
        assertEquals(rows(DeckBlock.WEATHER, DeckBlock.TOOLS, DeckBlock.BRIEF, DeckBlock.NOW), up.take(4))
        val down = DeckItem.moved(order, shown, 0, shown.lastIndex)
        assertEquals(DeckItem(DeckBlock.WEATHER), down.last())
        assertEquals(order.toSet(), down.toSet())
        assertEquals(order, DeckItem.moved(order, shown, 2, 2))
        assertEquals(order, DeckItem.moved(order, shown, 0, 99))
    }

    @Test fun `the arranged order is saved on its own and survives other saves`() {
        val mine = rows(DeckBlock.TOOLS) + (usual - DeckItem(DeckBlock.TOOLS))
        val json = DeckConfig.withBlocks("{\"reminders\":1}", mine, DeckItem.STARTER)
        assertEquals(mine, DeckItem.inOrder(DeckConfig.layout(json)))
        // Saving the switches, as Windows does, leaves it alone, and the PC's own order isn't touched by it.
        val after = DeckConfig.withLayout(json, DeckLayout().toggled(HomeCard.WORKLOG))
        assertEquals(mine, DeckConfig.layout(after).blocks)
        assertEquals(DeckLayout().order, DeckConfig.layout(json).order)
        assertEquals(true, "reminders" in after)
        assertEquals(usual, DeckItem.inOrder(DeckConfig.layout(DeckConfig.withBlocks(after, emptyList(), DeckItem.STARTER))))
        // Unknown names are dropped, and missing sections slot in where they usually sit.
        assertEquals(usual.take(6) + rows(DeckBlock.TOOLS, DeckBlock.RAIL, DeckBlock.WORKLOG, DeckBlock.SPEND, DeckBlock.MORE),
            DeckItem.inOrder(DeckConfig.layout("{\"deckBlocks\":[\"TOOLS\",\"THEN\",\"tool:gone\",\"RAIL\"]}")))
    }

    @Test fun `an order saved before tool cards gets weather, Drinks after Also today, and keeps the rest`() {
        val saved = listOf("BRIEF", "UP_NEXT", "RAIL", "NOW", "THEN", "WORKLOG", "ALSO", "TOOLS", "SPEND", "MORE")
        val l = DeckConfig.layout("{\"deckBlocks\":[${saved.joinToString(",") { "\"$it\"" }}]}")
        // Then is part of Now now, so its row goes.
        assertEquals(listOf("WEATHER") + (saved - "THEN").flatMap { if (it == "ALSO") listOf(it, "tool:drinks") else listOf(it) }, DeckItem.inOrder(l).map { it.id })
    }

    @Test fun `tool cards are saved, move like sections and none stays none`() {
        val cards = listOf(HangarTool.DRINKS, HangarTool.ERRANDS)
        val order = DeckItem.inOrder(DeckLayout(toolCards = cards))
        assertEquals(listOf(drinks, errands), order.subList(5, 7))
        val moved = DeckItem.moved(order, order, 6, order.lastIndex)
        val l = DeckConfig.layout(DeckConfig.withBlocks(null, moved, cards))
        assertEquals(cards, l.toolCards)
        assertEquals(errands, DeckItem.inOrder(l).last())
        // One added later goes after the last card; one that's no longer a card isn't drawn.
        val later = DeckItem.inOrder(l.copy(toolCards = cards + HangarTool.HOME))
        assertEquals(DeckItem(tool = HangarTool.HOME), later.last())
        assertEquals(false, errands in DeckItem.inOrder(l.copy(toolCards = listOf(HangarTool.DRINKS))))
        assertEquals(emptyList<HangarTool>(), DeckConfig.layout(DeckConfig.withBlocks(null, moved, emptyList())).toolCards)
    }

    @Test fun `phone sections put the agenda after the weather and they move apart`() {
        val l = DeckLayout()
        assertEquals(listOf(DeckSection.WEATHER, DeckSection.AGENDA, DeckSection.INBOX, DeckSection.TOP_TASKS, DeckSection.SPEND, DeckSection.MORE), DeckSection.inOrder(l))
        val agendaFirst = DeckSection.moved(l, DeckSection.AGENDA, DeckSection.WEATHER)
        assertEquals(listOf(DeckSection.AGENDA, DeckSection.WEATHER, DeckSection.INBOX, DeckSection.TOP_TASKS, DeckSection.SPEND, DeckSection.MORE), DeckSection.inOrder(agendaFirst))
        assertEquals(true, agendaFirst.order.indexOf(HomeCard.TODAY) < agendaFirst.order.indexOf(HomeCard.WEATHER))
        val weatherLast = DeckSection.moved(l, DeckSection.WEATHER, null)
        assertEquals(DeckSection.AGENDA, DeckSection.inOrder(weatherLast).first())
        assertEquals(false, weatherLast.order.indexOf(HomeCard.WEATHER) < weatherLast.order.indexOf(HomeCard.TODAY))
        assertEquals(HomeCard.values().toSet(), weatherLast.order.toSet())
        assertEquals(HomeCard.values().size, weatherLast.order.size)
        val more = DeckSection.moved(l, DeckSection.MORE, DeckSection.WEATHER)
        assertEquals(listOf(DeckSection.MORE, DeckSection.WEATHER, DeckSection.AGENDA, DeckSection.INBOX, DeckSection.TOP_TASKS, DeckSection.SPEND), DeckSection.inOrder(more))
    }

    @Test fun `a saved order gains the calendar straight after the weather and drops nothing`() {
        val json = "{\"cards\":[\"NEXT_STEP\",\"WEATHER\",\"MOOD\",\"TOP_TASKS\"],\"hiddenCards\":[\"MOOD\"]}"
        val l = DeckConfig.layout(json)
        assertEquals(HomeCard.TODAY, l.order[l.order.indexOf(HomeCard.WEATHER) + 1])
        assertEquals(true, HomeCard.MOOD in l.hidden)
        assertEquals(HomeCard.values().size, l.order.distinct().size)
        assertEquals(true, l.order.containsAll(HomeCard.values().toList()))
    }

    @Test fun `a saved order that already placed the calendar keeps that place`() {
        val json = "{\"cards\":[\"TODAY\",\"NEXT_STEP\",\"WEATHER\"],\"hiddenCards\":[]}"
        val l = DeckConfig.layout(json)
        assertEquals(HomeCard.TODAY, l.order.first())
        assertEquals(HomeCard.values().size, l.order.size)
    }
}
