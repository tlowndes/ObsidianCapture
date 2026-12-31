package uk.tomlowndes.capture

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val HM = DateTimeFormatter.ofPattern("HH:mm")

/** What opens over a step and comes back to it, so nothing on the step is lost. */
private enum class ShutAside { SORT, MIGRATE }

/**
 * Shut down (daily-flow-v2). Step 1 moves everything left to tomorrow in one tap, with a menu on each for another
 * day or to drop it. Then the check-in, the week's review on Sundays, and always last, tomorrow: the first event,
 * what to get ready, and the first thing to do. The morning's planning is on the Deck.
 */
@Composable
fun ShutDownScreen(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Fixed when it opens, so carrying on past midnight still shuts down the day you started with.
    val today = remember { LocalDate.now() }
    var lists by remember { mutableStateOf<TaskLists?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val moves = remember { mutableStateMapOf<String, ShutMove>() }
    var saving by remember { mutableStateOf(false) }
    var aside by remember { mutableStateOf<ShutAside?>(null) }
    var checkedIn by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf(ShutStep.LEFT) }
    /** Tomorrow's first task when it was chosen here; until then it's the first one due. */
    var first by remember { mutableStateOf<TaskItem?>(null) }

    LaunchedEffect(vault) {
        val uri = vault ?: return@LaunchedEffect
        val written = runCatching { withContext(Dispatchers.IO) { Journal.written(appVault(ctx, uri), today) } }.getOrDefault(false)
        // Only before setting off, so the step count doesn't change halfway through.
        if (step == ShutStep.LEFT) checkedIn = written
    }
    LaunchedEffect(vault, reload) {
        val uri = vault ?: return@LaunchedEffect
        // The last lists read show at once; the vault read below then refreshes them.
        if (lists == null) lists = withContext(Dispatchers.IO) { TaskSnapshot.load(ctx) }
        val fresh = withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).listTaskLists().also { TaskSnapshot.save(ctx, it) } } }
        fresh.onSuccess { lists = it }.onFailure { if (lists == null) lists = TaskLists(emptyList(), emptyList()) }
    }

    // The Day Receipt is the last, optional step (switched off on the receipt itself).
    val offerReceipt = remember { prefs.receiptInShutDown }
    val steps = ShutDown.steps(today, checkedIn, offerReceipt)
    val at = steps.indexOf(step)
    fun next() { steps.getOrNull(at + 1)?.let { step = it } }
    fun previous() { if (at > 0) step = steps[at - 1] else onBack() }

    // Sort and Migrate open here rather than as screens of their own, so Shut down keeps its place.
    when (aside) {
        ShutAside.SORT -> { BackHandler { aside = null; reload++ }; TriageScreen(vault, prefs, snack) { aside = null; reload++ }; return }
        ShutAside.MIGRATE -> { BackHandler { aside = null; reload++ }; MigrateScreen(vault, prefs, snack) { aside = null; reload++ }; return }
        null -> {}
    }
    BackHandler(enabled = at > 0) { previous() }

    fun moveAll(left: List<TaskItem>) {
        val uri = vault ?: return
        if (saving) return
        if (left.isEmpty()) { next(); return }
        saving = true
        scope.launch {
            var failed: Throwable? = null
            withContext(Dispatchers.IO) {
                val w = VaultWriter(ctx, uri)
                left.forEach { t ->
                    val m = moves[t.raw] ?: ShutMove(today.plusDays(1))
                    runCatching { if (m.drop) w.cancelTask(t, today) else { w.rescheduleTask(t, m.to); MovedLog.note(ctx, t, m.to) } }.onFailure { failed = it }
                }
                // Read back before moving on, so tomorrow's step already has what was moved.
                runCatching { w.listTaskLists().also { TaskSnapshot.save(ctx, it) } }.onSuccess { lists = it }
            }
            saving = false
            // Anything that didn't save is still in the list, so stay here for another go.
            failed?.let { snack.showSnackbar("Some didn't save: ${it.message ?: "try again"}") } ?: next()
        }
    }

    fun finish(pick: TaskItem?) {
        val uri = vault ?: return onBack()
        if (saving) return
        saving = true
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val tomorrow = today.plusDays(1)
                    if (pick != null && pick.due != tomorrow) { VaultWriter(ctx, uri).rescheduleTask(pick, tomorrow); MovedLog.note(ctx, pick, tomorrow) }
                    // Noted in the vault too, so Windows stops asking.
                    DeckConfig.markShutDown(appVault(ctx, uri), today, pick?.let { DayQueue.key(it) })
                }
            }.onSuccess { prefs.shutDownOn = today.toString(); saving = false; if (offerReceipt) step = ShutStep.RECEIPT else onBack() }
                .onFailure { saving = false; snack.showSnackbar("Couldn't save that: ${it.message ?: "try again"}") }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { previous() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Muted) }
            Text("Shut down", fontSize = TextTitle, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${at + 1} of ${steps.size}", fontSize = TextSmall, color = Muted, modifier = Modifier.padding(end = 6.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            steps.forEachIndexed { i, _ ->
                Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(when { i < at -> Green; i == at -> Primary; else -> Outline }))
            }
        }
        val l = lists
        if (vault == null) { Text("Pick your vault in Settings first.", color = Muted); return@Column }
        if (l == null) { Text("Loading…", color = Muted); return@Column }
        when (step) {
            ShutStep.LEFT -> LeftStep(l, today, moves, saving, onSort = { aside = ShutAside.SORT }) { moveAll(it) }
            ShutStep.CHECK_IN -> {
                Box(Modifier.weight(1f, fill = false)) {
                    val on = remember { CalendarSync.cached(ctx).flatMap { it.events }.count { !it.allDay && it.on(today) } }
                    JournalSheet(vault, on, snack) { next() }
                }
                Text("Skip check-in", fontSize = TextSmall, color = Muted, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().clickable { next() }.padding(vertical = 14.dp))
            }
            ShutStep.WEEK -> {
                Box(Modifier.weight(1f)) { WeeklyScreen(vault, snack, prefs, onMigrate = { aside = ShutAside.MIGRATE }, inStep = true) { reload++; next() } }
                BigButton("Next · tomorrow") { reload++; next() }
            }
            ShutStep.TOMORROW -> TomorrowStep(
                vault, prefs, today.plusDays(1), l.open, first ?: ShutDown.firstPick(l.open, emptyList(), today.plusDays(1)), saving,
                onPick = { first = it }
            ) { finish(it) }
            ShutStep.RECEIPT -> DayReceiptScreen(vault, prefs, snack, inStep = true) { onBack() }
        }
    }
}

@Composable
private fun LeftStep(l: TaskLists, today: LocalDate, moves: MutableMap<String, ShutMove>, saving: Boolean, onSort: () -> Unit, onMove: (List<TaskItem>) -> Unit) {
    val left = ShutDown.left(l.open, today)
    val slipped = DayQueue.slipped(l.open, today).size
    val done = remember(l) { WeeklyReview.doneFrom(l.done, today).count { it.done == today } }
    var dating by remember { mutableStateOf<TaskItem?>(null) }
    fun moveOf(t: TaskItem) = moves[t.raw] ?: ShutMove(today.plusDays(1))
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(ShutDown.question(left.size), fontSize = TextTitle, fontWeight = FontWeight.SemiBold)
        if (done > 0) Text("You got $done done today.", fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 2.dp))
        if (left.isNotEmpty()) ListCard(Modifier.padding(top = 12.dp)) {
            left.forEachIndexed { i, t ->
                if (i > 0) HorizontalDivider(color = Outline)
                LeftRow(t, moveOf(t), today, onChange = { moves[t.raw] = it }) { dating = t }
            }
        }
        SlippedRow(slipped, Modifier.padding(top = 10.dp), onSort)
        val dropping = left.count { moveOf(it).drop }
        BigButton(if (saving) "Saving…" else ShutDown.button(left.size - dropping, dropping)) { onMove(left) }
    }
    dating?.let { t ->
        PickDateDialog(today.plusDays(1), onPick = { d -> dating = null; moves[t.raw] = ShutMove(d) }, onDismiss = { dating = null })
    }
}

/** One leftover: tap it to pick another day, or to drop it. */
@Composable
private fun LeftRow(t: TaskItem, move: ShutMove, today: LocalDate, onChange: (ShutMove) -> Unit, onDate: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val word = ShutDown.word(move, today)
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Change where it goes") { open = true }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(TaskViews.plainText(t), fontSize = TextBody, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            color = if (move.drop) Muted else TextMain)
        Box {
            Text("$word ▾", fontSize = TextSmall, color = if (move.drop) Warn else Primary)
            DropdownMenu(open, onDismissRequest = { open = false }) {
                ShutDown.days(today).forEach { d ->
                    DropdownMenuItem(text = { Text(ShutDown.word(ShutMove(d), today)) }, onClick = { open = false; onChange(ShutMove(d)) })
                }
                DropdownMenuItem(text = { Text("Pick a date…") }, onClick = { open = false; onDate() })
                HorizontalDivider(color = Outline)
                DropdownMenuItem(text = { Text("Drop it", color = Warn) }, onClick = { open = false; onChange(ShutMove(null, drop = true)) })
            }
        }
    }
}

/** How many Get ready rows show before "more". */
private const val READY_SHOWN = 5

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TomorrowStep(
    vault: Uri?, prefs: AppPrefs, tomorrow: LocalDate, tasks: List<TaskItem>, pick: TaskItem?, saving: Boolean,
    onPick: (TaskItem) -> Unit, onDone: (TaskItem?) -> Unit,
) {
    val ctx = LocalContext.current
    var trip by remember { mutableStateOf<Trip?>(null) }
    var kits by remember { mutableStateOf<List<Kit>>(emptyList()) }
    var ticked by remember { mutableStateOf(prefs.nightTicks) }
    var all by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    LaunchedEffect(vault) {
        val uri = vault ?: return@LaunchedEffect
        // The calendar shows at once; travel time and the forecast can take a moment.
        withContext(Dispatchers.IO) { runCatching { appVault(ctx, uri).let { v -> Kits.loadAll(v) to NightLoader.quick(ctx, v) } } }
            .onSuccess { kits = it.first; trip = it.second }
        withContext(Dispatchers.IO) { runCatching { NightLoader.load(ctx, appVault(ctx, uri)) } }.onSuccess { trip = it }
        if (trip == null) trip = Trip(null, null, null, null, null, 0, null, tomorrow)
    }
    val t = trip
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        HeroCard("Tomorrow") {
            HeroTitle(when {
                t == null -> "Looking at tomorrow…"
                t.title == null -> "Nothing in the calendar"
                else -> "First up: ${t.title}" + (t.start?.let { ", ${it.format(HM)}" } ?: "")
            })
            val meta = listOfNotNull(t?.leaveBy?.let { "Leave by ${it.format(HM)}" }, t?.let { ShutDown.sky(it) }).joinToString(" · ")
            if (meta.isNotEmpty()) Text(meta, fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted)
        }
        // Night Pad's list and ticks, so what's packed tonight is ticked on Launch Pad in the morning.
        val items = if (t == null) emptyList() else NightPad.items(kits, t)
        if (items.isNotEmpty()) {
            SectionLabel("Get ready")
            val shown = if (all || items.size <= READY_SHOWN + 1) items else items.take(READY_SHOWN)
            RowsCard(shown.map { i ->
                @Composable {
                    val on = i.item.name in ticked
                    fun toggle() {
                        ticked = if (on) ticked - i.item.name else ticked + i.item.name
                        prefs.nightTicks = ticked
                        if (i.group == KitGroup.BAG) prefs.nightBag = if (on) prefs.nightBag - i.item.name else prefs.nightBag + i.item.name
                    }
                    QuietRow(null, DeckPad.nightLine(i), i.item.reason, textColour = if (on) Muted else TextMain, strike = on,
                        onClick = { toggle() }, lead = { TickBox(done = on, onClick = { toggle() }, outline = Primary) })
                }
            })
            if (shown.size < items.size) Text("+ ${items.size - shown.size} more ›", fontSize = TextSmall, color = Muted,
                modifier = Modifier.clickable { all = true }.padding(horizontal = 14.dp, vertical = 10.dp))
        }
        SectionLabel("Your first pick")
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1).clickable { choosing = true }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Text("◎", fontSize = TextBody, color = Muted)
            Column(Modifier.weight(1f)) {
                Text(pick?.let { TaskViews.plainText(it) } ?: "Nothing picked yet", fontSize = TextBody, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (pick == null) Muted else TextMain)
                val meta = pick?.let { taskMeta(it, about = false) }.orEmpty()
                if (meta.isNotEmpty()) Text(meta, fontSize = TextCaption, color = Muted)
            }
            Text(if (pick == null) "Choose" else "Change", fontSize = TextSmall, color = Primary)
        }
        BigButton(if (saving) "Saving…" else "Done for today 🌙") { onDone(pick) }
    }
    if (choosing) ModalBottomSheet(onDismissRequest = { choosing = false }, containerColor = Surface2) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = 28.dp)) {
            Text("What's first tomorrow?", fontSize = TextTitle, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
            val choices = DayQueue.choices(tasks, tomorrow, max = 12)
            if (choices.isEmpty()) Text("No open tasks to pick from.", fontSize = TextBody, color = Muted)
            RowsCard(choices.map { c ->
                @Composable {
                    QuietRow(if (c.raw == pick?.raw) "●" else "○", TaskViews.plainText(c), Deck.minutes(c)?.let { TaskRules.minutesLabel(it) },
                        onClick = { choosing = false; onPick(c) })
                }
            })
        }
    }
}

@Composable
private fun BigButton(text: String, onClick: () -> Unit) =
    Text(text, color = OnPrimary, fontSize = TextBody, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 14.dp, bottom = 16.dp).fillMaxWidth().clip(CircleShape).background(Primary).clickable(onClick = onClick).padding(vertical = 13.dp))
