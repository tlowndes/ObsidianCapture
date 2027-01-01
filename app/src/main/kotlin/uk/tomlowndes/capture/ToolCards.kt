package uk.tomlowndes.capture

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.floor

// ---- Hangar tools as full cards on the Deck (deck-cards-v1) ----

private val HM = DateTimeFormatter.ofPattern("HH:mm")

/** Rows on one card before the rest wait behind Open. */
private const val MAX_ROWS = 4

/** What a tool's card shows, for the Add a tool sheet. */
internal val HangarTool.cardLine: String
    get() = when (this) {
        HangarTool.DRINKS -> "A ＋ for each drink"
        HangarTool.ERRANDS -> "What to get, with ticks"
        HangarTool.LENT_OUT -> "Who's got what, with ticks"
        HangarTool.HOME -> "Chores that need doing, with ticks"
        HangarTool.DID_I -> "Meds, door, hob, one tap each"
        HangarTool.LAUNCH_PAD -> "Next trip, leave by, what's left"
        HangarTool.NIGHT_PAD -> "What's left to pack"
        HangarTool.REFILL -> "Days left for each med"
        HangarTool.COOL_OFF -> "What's waiting, time left"
        HangarTool.PRINT -> "Tickets, slips and lists"
        HangarTool.PROJECTS -> "Active projects and their next steps"
        else -> blurb
    }

/** The tools that can be a card, the ones with something to do on them first. The rest have a section of their own. */
internal val CARD_TOOLS: List<HangarTool> = listOf(
    HangarTool.DRINKS, HangarTool.PROJECTS, HangarTool.ERRANDS, HangarTool.LENT_OUT, HangarTool.HOME, HangarTool.DID_I, HangarTool.LAUNCH_PAD, HangarTool.NIGHT_PAD,
    HangarTool.REFILL, HangarTool.COOL_OFF, HangarTool.PRINT,
).let { first -> first + HangarTool.values().filter { t -> t !in first && t.ready && Element.forTool(t)?.deckTile == true } }

/** [tool]'s card. A tool with nothing to tick or count says its status and opens. [onChanged] is for anything the rest of the Deck shows too. */
@Composable
internal fun ToolCard(
    tool: HangarTool, vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, refresh: Int,
    chores: List<Chore>, onChoreDone: (Chore) -> Unit, onPrint: (Printable) -> Unit, onChanged: () -> Unit, onOpen: () -> Unit,
) {
    when (tool) {
        HangarTool.DRINKS -> DrinksCard(vault, snack, refresh, onOpen)
        HangarTool.ERRANDS -> ErrandsCard(vault, prefs, snack, refresh, onChanged, onOpen)
        HangarTool.HOME -> HomeCardBody(chores, onChoreDone, onOpen)
        HangarTool.DID_I -> DidICard(vault, snack, refresh, onOpen)
        HangarTool.LAUNCH_PAD -> LaunchPadCard(vault, prefs, refresh, onOpen)
        HangarTool.NIGHT_PAD -> NightPadCard(vault, prefs, refresh, onOpen)
        HangarTool.REFILL -> RefillCard(vault, refresh, onOpen)
        HangarTool.COOL_OFF -> CoolOffCard(vault, refresh, onOpen)
        HangarTool.PRINT -> PrintCard(vault, refresh, onPrint, onOpen)
        HangarTool.LENT_OUT -> LentOutCard(vault, prefs, snack, refresh, onChanged, onOpen)
        HangarTool.PROJECTS -> ProjectsCard(vault, prefs, refresh, onOpen)
        else -> {
            val status = rememberToolStatus(vault, prefs, listOf(tool), refresh)
            RowSurface(tool.title, status(tool).first, icon = tool.icon, link = "Open ›", iconColour = tool.colour(), modifier = Modifier.padding(bottom = 10.dp), onClick = onOpen)
        }
    }
}

/** The card every tool shares: its icon and name, Open, then what's useful from it. */
@Composable
private fun ToolShell(t: HangarTool, onOpen: () -> Unit, sub: String? = null, content: @Composable ColumnScope.() -> Unit) {
    SurfaceCard(Modifier.padding(bottom = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(SmallShape).clickable(onClickLabel = "Open ${t.title}", onClick = onOpen).padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                Text(t.icon, fontSize = TextTitle, color = t.colour(), maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics { })
            }
            Column(Modifier.weight(1f)) {
                Text(t.title, fontSize = TextBody, maxLines = 1)
                if (sub != null) Text(sub, fontSize = TextSmall, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            Text("Open ›", fontSize = TextLink, color = Primary, fontWeight = FontWeight.SemiBold)
        }
        content()
    }
}

/** A card's one line when there's nothing to list. */
@Composable
private fun CardNote(text: String) = Text(text, fontSize = TextSmall, color = Muted, modifier = Modifier.padding(start = 2.dp, top = 10.dp))

/** Up to [max] of [items], then how many more there are. */
@Composable
private fun <T> CardRows(items: List<T>, onOpen: () -> Unit, max: Int = MAX_ROWS, row: @Composable (T, Boolean) -> Unit) {
    val shown = items.take(max)
    val more = items.size - shown.size
    Column(Modifier.padding(top = 4.dp)) {
        shown.forEachIndexed { i, it -> row(it, i < shown.lastIndex || more > 0) }
        if (more > 0) AddLink("$more more ›", onClick = onOpen)
    }
}

// ---- Drinks ----

@Composable
private fun DrinksCard(vault: Uri?, snack: SnackbarHostState, refresh: Int, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    var note by remember { mutableStateOf<HabitsNote?>(null) }
    LaunchedEffect(vault, refresh) {
        val uri = vault ?: return@LaunchedEffect
        note = runCatching { VaultMirror.load(ctx, uri, { if (note == null) note = it }) { v -> Habits.load(v) } }.getOrDefault(note)
    }
    suspend fun change(d: Drink, by: Int): Boolean {
        val uri = vault ?: return false
        return changeDrinks(ctx, uri) { Drinks.add(it, today, d, by) }
            .onSuccess { note = it }.onFailure { snack.showSnackbar("Couldn't save it: ${it.message}") }.isSuccess
    }
    fun add(d: Drink) = scope.launch {
        if (!change(d, 1)) return@launch
        val n = note?.let { Drinks.count(it, d, today) } ?: return@launch
        snack.currentSnackbarData?.dismiss()
        if (snack.showSnackbar("${d.name} added. $n today.", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) change(d, -1)
    }
    ToolShell(HangarTool.DRINKS, onOpen) {
        val n = note ?: return@ToolShell CardNote("Loading…")
        val list = n.drinks.drinks
        if (list.isEmpty()) return@ToolShell CardNote("No drinks yet. Open it to add one.")
        val across = if (list.size == 2 || list.size == 4) 2 else minOf(3, list.size)
        Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            list.chunked(across).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { d ->
                        val sub = if (d.water) "${Habits.litres(n.day(today).waterMl)} L of ${Habits.litres(n.waterGoalMl)} L" else "today"
                        DrinkBox(d, Drinks.count(n, d, today), sub, Modifier.weight(1f)) { add(d) }
                    }
                    repeat(across - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun DrinkBox(d: Drink, count: Int, sub: String, modifier: Modifier, onAdd: () -> Unit) {
    Column(modifier.clip(CardShape).background(Surface2).padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(d.label, fontSize = TextSmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("$count", fontSize = TextHero, fontWeight = FontWeight.Bold)
        Text(sub, fontSize = TextCaption, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(
            Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 44.dp).clip(PillShape).background(Primary).clickable(onClick = onAdd)
                .semantics { contentDescription = "Add one ${d.name}. $count today" }, contentAlignment = Alignment.Center
        ) { Text("＋", fontSize = TextTitle, fontWeight = FontWeight.Bold, color = OnPrimary, modifier = Modifier.clearAndSetSemantics { }) }
    }
}

// ---- Errands ----

/** One thing to get or do: a tagged task, or an item on the Shopping list as it's written there. */
private data class ErrandRow(val text: String, val where: String, val task: TaskItem?, val shopping: String?)

private fun loadErrands(ctx: Context, uri: Uri): List<ErrandRow> {
    val v = appVault(ctx, uri)
    val shop = ErrandNudges.shopTag(ctx)
    val shopping = Recipes.shopping(v)?.let { Recipes.shoppingOpen(it) }.orEmpty()
    return Errands.errands(VaultWriter(ctx, uri).listTasks(), shopping, Errands.places(v), shop).flatMap { e ->
        val where = e.place?.label ?: e.tag
        e.tasks.mapIndexed { i, t -> ErrandRow(e.items[i], where, t, null) } +
            (if (e.tag == shop) shopping.mapIndexed { i, s -> ErrandRow(e.items[e.tasks.size + i], where, null, s) } else emptyList())
    }
}

@Composable
private fun ErrandsCard(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, refresh: Int, onChanged: () -> Unit, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<ErrandRow>?>(null) }
    LaunchedEffect(vault, refresh) {
        val uri = vault ?: return@LaunchedEffect
        rows = withContext(Dispatchers.IO) { runCatching { loadErrands(ctx, uri) } }.getOrDefault(rows)
    }
    fun tick(r: ErrandRow) {
        val uri = vault ?: return
        rows = rows?.minus(r)
        scope.launch {
            // What puts it back, once it's saved.
            val undo = withContext(Dispatchers.IO) {
                runCatching<() -> Unit> {
                    if (r.task != null) VaultWriter(ctx, uri).completeTask(r.task, prefs.recurring).let { c -> { VaultWriter(ctx, uri).restoreTask(r.task, c) } }
                    else { Recipes.tickShopping(appVault(ctx, uri), r.shopping!!); { Recipes.tickShopping(appVault(ctx, uri), r.shopping, done = false) } }
                }
            }
            onChanged()
            undo.onFailure { snack.showSnackbar("Failed: ${it.message}") }
            undo.onSuccess { back ->
                if (snack.showSnackbar("${r.text} done", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                    withContext(Dispatchers.IO) { runCatching { back() } }.onFailure { snack.showSnackbar("Failed: ${it.message}") }
                    onChanged()
                }
            }
        }
    }
    ToolShell(HangarTool.ERRANDS, onOpen) {
        val list = rows ?: return@ToolShell CardNote("Loading…")
        if (list.isEmpty()) return@ToolShell CardNote("Nothing to get. Add @tesco or a place to any task.")
        CardRows(list, onOpen) { r, line -> LineRow(r.text, r.where, divider = line, lead = { TickBox(done = false, onClick = { tick(r) }) }) }
    }
}

// ---- Home ----

@Composable
private fun HomeCardBody(chores: List<Chore>, onDone: (Chore) -> Unit, onOpen: () -> Unit) {
    val today = LocalDate.now()
    ToolShell(HangarTool.HOME, onOpen) {
        val due = Chores.due(chores, today)
        if (due.isEmpty()) return@ToolShell CardNote("Nothing needs doing.")
        CardRows(due, onOpen) { c, line ->
            LineRow(c.label, choreWhen(c, today), subColour = choreColour(c.fill(today)), divider = line, lead = { TickBox(done = false, onClick = { onDone(c) }) })
        }
    }
}

// ---- Did I? ----

@Composable
private fun DidICard(vault: Uri?, snack: SnackbarHostState, refresh: Int, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    var list by remember { mutableStateOf<List<DidStatus>?>(null) }
    LaunchedEffect(vault, refresh) {
        val uri = vault ?: return@LaunchedEffect
        list = runCatching { VaultMirror.load(ctx, uri, { if (list == null) list = it }) { v -> DidI.today(v, today) } }.getOrDefault(list)
    }
    fun yes(c: DidCheck) {
        val uri = vault ?: return
        scope.launch {
            val s = withContext(Dispatchers.IO) { runCatching { DidI.stamp(appVault(ctx, uri), c.name) } }
                .getOrElse { snack.showSnackbar("Couldn't save: ${it.message}"); return@launch }
            list = list?.map { if (it.check == c) it.copy(at = s.time) else it }
            DidWidgets.changed(ctx)
            if (snack.showSnackbar("${c.name} logged at ${s.time.format(HM)}", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                withContext(Dispatchers.IO) { runCatching { DidI.undo(appVault(ctx, uri), today, s); DidI.today(appVault(ctx, uri), today) } }
                    .onSuccess { list = it }.onFailure { snack.showSnackbar("Couldn't undo: ${it.message}") }
                DidWidgets.changed(ctx)
            }
        }
    }
    ToolShell(HangarTool.DID_I, onOpen) {
        val checks = list ?: return@ToolShell CardNote("Loading…")
        if (checks.isEmpty()) return@ToolShell CardNote("No checks yet. Open it to add one.")
        // Still to do first, so a long list never hides one behind the ones you've done.
        CardRows(checks.sortedBy { it.at != null }, onOpen) { s, line ->
            LineRow("${s.check.emoji} ${s.check.name}", divider = line, titleColour = if (s.at != null) Muted else TextMain, lead = { TickBox(done = s.at != null, onClick = { if (s.at == null) yes(s.check) }) },
                trailing = { Text(s.at?.format(HM) ?: "Not yet", fontSize = TextSmall, color = Muted) })
        }
    }
}

// ---- Launch Pad ----

@Composable
private fun LaunchPadCard(vault: Uri?, prefs: AppPrefs, refresh: Int, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    var pad by remember { mutableStateOf<PadData?>(null) }
    var got by remember(refresh) { mutableStateOf(prefs.launchTicks + prefs.packedLastNight) }
    LaunchedEffect(vault, refresh) {
        val uri = vault ?: return@LaunchedEffect
        pad = withContext(Dispatchers.IO) { runCatching { loadPad(ctx, uri) } }.getOrDefault(pad)
    }
    val d = pad
    val by = d?.let { LaunchPad.leaveBy(it.trip) }
    val sub = when {
        d == null -> null
        d.trip.title != null && by != null -> "${d.trip.title} · leave by ${by.format(HM)}"
        else -> "Nothing planned · everyday list"
    }
    ToolShell(HangarTool.LAUNCH_PAD, onOpen, sub) {
        if (d == null) return@ToolShell CardNote("Loading…")
        val on = prefs.launchKitsOn
        val items = Kits.packs(Kits.active(d.kits, d.trip, on, prefs.launchKitsOff), d.trip, on).flatMap { it.items }.filter { it.name !in prefs.launchSkips }.distinctBy { it.name }
        val left = items.filter { it.name !in got }
        when {
            items.isEmpty() -> CardNote("Nothing to grab")
            left.isEmpty() -> CardNote("✓ All ${items.size} grabbed")
            else -> CardRows(left, onOpen) { i, line ->
                LineRow("${i.emoji} ${i.name}".trim(), divider = line, lead = { TickBox(done = false, onClick = { prefs.launchTicks = prefs.launchTicks + i.name; got = got + i.name }) })
            }
        }
    }
}

// ---- Night Pad ----

@Composable
private fun NightPadCard(vault: Uri?, prefs: AppPrefs, refresh: Int, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    var night by remember { mutableStateOf<Pair<Trip, List<Kit>>?>(null) }
    var got by remember(refresh) { mutableStateOf(prefs.nightTicks) }
    LaunchedEffect(vault, refresh) {
        val uri = vault ?: return@LaunchedEffect
        night = withContext(Dispatchers.IO) { runCatching { val v = appVault(ctx, uri); NightLoader.load(ctx, v) to Kits.loadAll(v) } }.getOrDefault(night)
    }
    val n = night
    ToolShell(HangarTool.NIGHT_PAD, onOpen, n?.first?.let { it.title?.let { t -> "For tomorrow: $t" } ?: "Nothing tomorrow · just charge up" }) {
        if (n == null) return@ToolShell CardNote("Loading…")
        val items = NightPad.items(Kits.active(n.second, n.first, prefs.launchKitsOn, prefs.launchKitsOff), n.first)
        val left = items.filter { it.item.name !in got }
        when {
            items.isEmpty() -> CardNote("Nothing to pack")
            left.isEmpty() -> CardNote("✓ All ${items.size} ready")
            else -> CardRows(left, onOpen) { i, line ->
                LineRow("${i.item.emoji} ${i.item.name}".trim(), i.item.reason, divider = line, lead = {
                    TickBox(done = false, onClick = {
                        prefs.nightTicks = prefs.nightTicks + i.item.name; got = got + i.item.name
                        if (i.group == KitGroup.BAG) prefs.nightBag = prefs.nightBag + i.item.name
                    })
                })
            }
        }
    }
}

// ---- Refill ----

@Composable
private fun RefillCard(vault: Uri?, refresh: Int, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val today = LocalDate.now()
    var meds by remember { mutableStateOf<List<Pair<Med, Int>>?>(null) }
    LaunchedEffect(vault, refresh) {
        val uri = vault ?: return@LaunchedEffect
        meds = withContext(Dispatchers.IO) {
            runCatching { val v = appVault(ctx, uri); Refill.load(v).let { ms -> val st = Refill.stamps(v, ms, today); ms.map { it to Refill.left(it, st) } } }
        }.getOrDefault(meds)
    }
    ToolShell(HangarTool.REFILL, onOpen) {
        val list = meds ?: return@ToolShell CardNote("Loading…")
        if (list.isEmpty()) return@ToolShell CardNote("Open it to add a med to count down.")
        CardRows(list.sortedBy { (m, left) -> Refill.runsOut(m, left, today) }, onOpen) { (m, left), line ->
            val order = Refill.needsOrder(m, left, today)
            val days = floor(left / m.perDay).toInt()
            LineRow(m.name, if (order) "Reorder today · ${Refill.runsOutWords(m, left, today)}" else Refill.runsOutWords(m, left, today).replaceFirstChar { it.uppercase(Locale.UK) },
                subColour = if (order) Amber else Muted, divider = line,
                trailing = { Text(if (days == 1) "1 day" else "$days days", fontSize = TextBody, fontWeight = FontWeight.SemiBold, color = if (order) Amber else TextMain) })
        }
    }
}

// ---- Cool-off ----

@Composable
private fun CoolOffCard(vault: Uri?, refresh: Int, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    var items by remember { mutableStateOf<List<CoolItem>?>(null) }
    LaunchedEffect(vault, refresh) {
        val uri = vault ?: return@LaunchedEffect
        items = withContext(Dispatchers.IO) { runCatching { CoolOff.cooling(CoolOff.load(appVault(ctx, uri))) } }.getOrDefault(items)
    }
    ToolShell(HangarTool.COOL_OFF, onOpen) {
        val list = items ?: return@ToolShell CardNote("Loading…")
        if (list.isEmpty()) return@ToolShell CardNote("Nothing waiting.")
        val now = LocalDateTime.now()
        CardRows(list, onOpen) { c, line ->
            val due = CoolOff.isDue(c, now)
            LineRow(c.what, c.price?.let { money(it) }, divider = line, onClick = onOpen,
                trailing = { Text(CoolOff.leftWords(c, now) + if (due) "" else " left", fontSize = TextSmall, color = if (due) Amber else Muted) })
        }
    }
}

// ---- Print ----

@Composable
private fun PrintCard(vault: Uri?, refresh: Int, onPrint: (Printable) -> Unit, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    var waiting by remember { mutableStateOf(0) }
    LaunchedEffect(vault, refresh) {
        val uri = vault ?: return@LaunchedEffect
        waiting = withContext(Dispatchers.IO) { runCatching { RailStatus.load(ctx, uri).toPrint } }.getOrDefault(waiting)
    }
    val rows = listOf(Printable.TICKETS, Printable.DAILY, Printable.WEEK, Printable.LIST)
    ToolShell(HangarTool.PRINT, onOpen) {
        CardRows(rows, onOpen) { p, line ->
            LineRow(p.title, if (p == Printable.TICKETS && waiting > 0) "$waiting to print" else p.line, divider = line, onClick = { onPrint(p) },
                subColour = if (p == Printable.TICKETS && waiting > 0) Amber else Muted, trailing = { Text("›", fontSize = TextTitle, color = Muted) })
        }
    }
}

// ---- Projects (one-in-one-out-v1) ----

/** Every active project with its next step, up to the five slots. One without a next step says so in amber. */
@Composable
private fun ProjectsCard(vault: Uri?, prefs: AppPrefs, refresh: Int, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    var all by remember { mutableStateOf(ProjectsCache.load(ctx)) }
    LaunchedEffect(vault, refresh) {
        val uri = vault ?: return@LaunchedEffect
        all = withContext(Dispatchers.IO) { runCatching { IdeaStore(ctx, uri, prefs).list().also { ProjectsCache.save(ctx, it) } } }.getOrDefault(all)
    }
    val active = all?.let { list -> ActiveSlots.counted(list).sortedByDescending { it.modified } }
    var open by remember { mutableStateOf(prefs.projectsOpen) }
    val stuck = active?.count { it.next.isNullOrBlank() } ?: 0
    val sub = when {
        active == null -> "Loading…"
        active.isEmpty() -> "Nothing active"
        else -> ActiveSlots.words(active.size) + if (stuck > 0) " · $stuck ${if (stuck == 1) "has" else "have"} no next step" else ""
    }
    // Like weather used to: a slim tile, and its blue panel when it's open. It stays how it was left.
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(CardShape).background(if (open) WeatherBg else Surface1).border(1.dp, if (open) WeatherBorder else Outline, CardShape)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Close Projects" else "Show projects") { open = !open; prefs.projectsOpen = open }.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                Text(HangarTool.PROJECTS.icon, fontSize = TextTitle, color = HangarTool.PROJECTS.colour(), maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics { })
            }
            Column(Modifier.weight(1f)) {
                Text(HangarTool.PROJECTS.title, fontSize = TextBody, maxLines = 1)
                Text(sub, fontSize = TextSmall, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            Text(if (open) "▴" else "▾", fontSize = TextTitle, color = Primary, modifier = Modifier.clearAndSetSemantics { })
        }
        if (open) Column(Modifier.padding(horizontal = 16.dp)) {
            active.orEmpty().forEach { p ->
                val next = p.next?.takeIf { it.isNotBlank() }
                HorizontalDivider(color = WeatherBorder)
                LineRow(p.title, next ?: "No next step yet", subColour = if (next == null) Amber else Muted, divider = false, onClick = { ProjectsOpen.on(p.title); onOpen() })
            }
            HorizontalDivider(color = WeatherBorder)
            AddLink("Open Projects ›", Modifier.padding(vertical = 2.dp), onClick = onOpen)
        }
    }
}

// ---- Lent Out (lent-out-tile-v1) ----

/** Lent and borrowed together, soonest back first. A tick means it's back. */
@Composable
private fun LentOutCard(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, refresh: Int, onChanged: () -> Unit, onOpen: () -> Unit) {
    val today = LocalDate.now()
    val book = rememberLoans(vault, prefs, snack, refresh, onChanged)
    val loans = book.loans
    ToolShell(HangarTool.LENT_OUT, onOpen, sub = loans?.takeIf { it.isNotEmpty() }?.let { Loan.totals(it) }) {
        if (loans == null) return@ToolShell CardNote("Loading…")
        if (loans.isEmpty()) return@ToolShell CardNote("Nothing lent or borrowed. Open it to add one.")
        CardRows(loans, onOpen) { l, line ->
            LineRow(l.title, l.sub, divider = line, onClick = onOpen, lead = { TickBox(done = false, onClick = { book.back(l) }) }, trailing = { LoanWhen(l, today) })
        }
    }
}
