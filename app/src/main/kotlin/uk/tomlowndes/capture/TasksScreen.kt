package uk.tomlowndes.capture

import androidx.compose.material3.minimumInteractiveComponentSize
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import androidx.compose.runtime.key
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton

/** Tasks tab: every open `#task` in the vault, filtered by tag, side or length, grouped by when it's due. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TasksScreen(
    vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, note: String? = null, onClearNote: () -> Unit = {},
    onStartFocus: (TaskItem, Int) -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenTriage: () -> Unit = {},
    onOpenGuardBackups: () -> Unit = {},
    onAddOn: (LocalDate) -> Unit = {},
    onOpenBills: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // The last lists read show at once; reload() then refreshes them from the vault.
    val snapshot = remember { TaskSnapshot.load(ctx) }
    val tasks = remember { mutableStateListOf<TaskItem>().apply { snapshot?.let { addAll(it.open) } } }
    val ticked = remember { mutableStateListOf<TickedTask>().apply { snapshot?.let { addAll(it.done) } } }
    // Rows mid-tick: green and struck through for a moment, then folding away before the note is written.
    val ticking = remember { mutableStateMapOf<TaskItem, Job>() }
    val leaving = remember { mutableStateListOf<TaskItem>() }
    val haptics = LocalHapticFeedback.current
    var loaded by remember { mutableStateOf(snapshot != null) }
    // Today's picks, in order (daily-flow-v2): the Deck's copy first, then the vault's.
    var picks by remember { mutableStateOf(DeckCache.load(ctx)?.dayDone?.picks(LocalDate.now()).orEmpty()) }
    // When this device ticked each done line ([TickLog]), for the recently-done list.
    var tickStamps by remember { mutableStateOf(emptyMap<String, Long>()) }
    var editing by remember { mutableStateOf<TaskItem?>(null) }
    var tag by remember { mutableStateOf(prefs.tasksTag?.takeIf { it != TaskViews.IDEA_TAG && it != TaskViews.EXPLORE_TAG }) }
    var filtering by remember { mutableStateOf(false) }
    var openSteps by remember { mutableStateOf(setOf<String>()) }
    var stepsOf by remember { mutableStateOf<TaskItem?>(null) }
    // Quick Task guard (quick-task-guard-v1): what looks off, and the Show me sheet.
    var quickAlert by remember { mutableStateOf<QuickGuard.Alert?>(null) }
    var guardSheet by remember { mutableStateOf<Long?>(null) }
    var filter by remember { mutableStateOf(TaskFilter.values().firstOrNull { it.name == prefs.tasksFilter }) }
    fun pickTag(t: String?) { tag = t; prefs.tasksTag = t }
    fun pickFilter(f: TaskFilter?) { filter = f; prefs.tasksFilter = f?.name }
    var sort by remember { mutableStateOf(TaskSort.values().firstOrNull { it.name == prefs.tasksSort } ?: TaskSort.DUE) }
    fun pickSort(s: TaskSort) { sort = s; prefs.tasksSort = s.name }
    val tagData = rememberTagData(vault)
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var view by remember { mutableStateOf(TasksOpen.take() ?: if (note != null) TasksView.LIST else if (prefs.tasksChores) TasksView.CHORES else if (prefs.tasksBills) TasksView.BILLS else if (prefs.tasksUpcoming) TasksView.UPCOMING else TasksView.LIST) }
    // Where things live (where-things-live-v1): which views Tasks has, and whether bills are in it at all.
    var places by remember { mutableStateOf<PlaceState?>(null) }
    LaunchedEffect(vault) {
        val uri = vault ?: return@LaunchedEffect
        places = withContext(Dispatchers.IO) { runCatching { PhonePlaces.load(ctx, uri, prefs) }.getOrNull() }
    }
    val billsHere = places?.main(Element.BILLS) ?: true
    val views = TasksView.values().filter { v ->
        val p = places ?: return@filter true
        when (v) {
            TasksView.BILLS -> p.main(Element.BILLS)
            TasksView.CHORES -> p.main(Element.CHORES)
            // Later holds every task that isn't for today, so it stays even with its calendar switched off.
            TasksView.LIST, TasksView.RAIL, TasksView.UPCOMING -> true
        }
    }
    LaunchedEffect(views) { if (view !in views) view = TasksView.LIST }
    LaunchedEffect(TasksOpen.view) { TasksOpen.take()?.let { view = it } }
    val upcoming = view == TasksView.UPCOMING
    val chores = view == TasksView.CHORES
    val billsView = view == TasksView.BILLS
    val railView = view == TasksView.RAIL
    val swipe = remember { prefs.taskSwipe }
    val swipes = remember { Triple(prefs.swipeRight, prefs.swipeLeft, prefs.swipeLongLeft) }
    // Select mode (multiselect-swipes-v1): long-press a row; the selected lines, by their raw text.
    val selected = remember { mutableStateListOf<String>() }
    val selecting = selected.isNotEmpty()
    fun toggleSelect(t: TaskItem) { if (t.raw in selected) selected.remove(t.raw) else selected.add(t.raw) }
    var flagging by remember { mutableStateOf<List<TaskItem>?>(null) }
    var tagging by remember { mutableStateOf<List<TaskItem>?>(null) }
    var bulkDate by remember { mutableStateOf<List<TaskItem>?>(null) }
    var removingAll by remember { mutableStateOf<List<TaskItem>?>(null) }
    BackHandler(enabled = selecting) { selected.clear() }
    var rescheduling by remember { mutableStateOf<TaskItem?>(null) }
    var mode by remember { mutableStateOf(UpcomingMode.values().firstOrNull { it.name == prefs.laterMode } ?: UpcomingMode.TASKS) }
    val calendarHere = places?.main(Element.UPCOMING) ?: true
    LaunchedEffect(calendarHere) { if (!calendarHere) mode = UpcomingMode.TASKS }
    // From the Deck's Calendar link: Later on its calendar, this once.
    LaunchedEffect(TasksOpen.onCalendar) {
        if (TasksOpen.onCalendar) { TasksOpen.onCalendar = false; if (calendarHere && mode == UpcomingMode.TASKS) mode = UpcomingMode.LIST }
    }
    val calendar = upcoming && mode != UpcomingMode.TASKS
    val dayView = mode == UpcomingMode.DAY
    // Week and Month (calendar-view-v1): the range on screen, read for itself, plus birthdays from People.
    var month by remember { mutableStateOf(java.time.YearMonth.now()) }
    var pickedDay by remember { mutableStateOf(LocalDate.now()) }
    var weekOf by remember { mutableStateOf(CalendarGrid.weekStart(LocalDate.now())) }
    var rangeEvents by remember { mutableStateOf<List<CalEvent>>(emptyList()) }
    var rangeTick by remember { mutableStateOf(0) }
    var birthdays by remember { mutableStateOf<Map<LocalDate, List<String>>>(emptyMap()) }
    var openEvent by remember { mutableStateOf<CalEvent?>(null) }
    var billsOpen by remember { mutableStateOf(false) }
    var addingBill by remember { mutableStateOf(false) }
    var breaking by remember { mutableStateOf<TaskItem?>(null) }
    var fitting by remember { mutableStateOf<AgendaItem.Gap?>(null) }
    // Energy reshuffle (energy-reshuffle-v1): the sheet, and today's level once a reshuffle is saved.
    var reshuffling by remember { mutableStateOf(false) }
    var reshuffled by remember { mutableStateOf(prefs.reshuffleLevel) }
    var cal by remember { mutableStateOf(CalendarSync.cached(ctx)) }
    var sources by remember { mutableStateOf<List<CalendarSource>>(emptyList()) }
    var travel by remember { mutableStateOf<TravelLine?>(null) }
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = LocalDateTime.now() } }
    // Upcoming reads the calendars the Deck keeps; it only fetches when that copy is over half an hour old.
    LaunchedEffect(vault, upcoming) {
        val uri = vault ?: return@LaunchedEffect
        if (!upcoming) return@LaunchedEffect
        sources = runCatching { VaultMirror.load(ctx, uri, { sources = it }) { v -> CalendarConfig.load(v) } }.getOrDefault(emptyList())
        cal = CalendarSync.cached(ctx)
        if (System.currentTimeMillis() - CalendarSync.lastSync(ctx) > CalendarSync.EVERY_MS)
            cal = withContext(Dispatchers.IO) { runCatching { CalendarSync.sync(ctx, uri) }.getOrDefault(cal) }
        travel = withContext(Dispatchers.IO) { runCatching { TravelFetch.line(ctx, cal.flatMap { it.events }) }.getOrNull() }
    }
    val rangeFrom = if (mode == UpcomingMode.MONTH) CalendarGrid.monthDays(month).first() else weekOf
    val rangeTo = if (mode == UpcomingMode.MONTH) CalendarGrid.monthDays(month).last() else weekOf.plusDays(6)
    LaunchedEffect(vault, upcoming, mode, rangeFrom, rangeTick) {
        val uri = vault ?: return@LaunchedEffect
        if (!upcoming || (mode != UpcomingMode.WEEK && mode != UpcomingMode.MONTH)) return@LaunchedEffect
        rangeEvents = withContext(Dispatchers.IO) { runCatching { CalendarSync.range(ctx, uri, rangeFrom, rangeTo) }.getOrDefault(rangeEvents) }
        birthdays = withContext(Dispatchers.IO) { runCatching { CalendarGrid.birthdays(People.list(appVault(ctx, uri)), rangeFrom, rangeTo) }.getOrDefault(emptyMap()) }
    }
    /** Changes one of the app's own events, then reads the calendars again. */
    fun editEvent(e: CalEvent, change: (AppEvent) -> AppEvent?) {
        val uri = vault ?: return
        openEvent = null
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val v = appVault(ctx, uri)
                    val own = AppEvents.load(v).firstOrNull { it.toCal() == e } ?: error("Couldn't find it in Events.md")
                    AppEvents.remove(v, own)
                    change(own)?.let { AppEvents.add(v, it) }
                    CalendarSync.refreshApp(ctx, uri)
                    CalendarSync.forgetRanges()
                }
            }
            cal = CalendarSync.cached(ctx); rangeTick++
            r.onFailure { snack.showSnackbar("Couldn't change the event: ${it.message}") }
        }
    }

    /** Quick Task first (quick to read), then the rest of the vault once the scan is done. */
    fun reload() {
        val uri = vault ?: return
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { VaultRoute.check(ctx, uri) } }
            if (!loaded) {
                withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).listQuickTasks() } }
                    .onSuccess { tasks.clear(); tasks.addAll(it) }
            }
            var printedLog = emptyList<Printed>()
            var stamps = emptyMap<String, Long>()
            withContext(Dispatchers.IO) { runCatching { DeckConfig.loadDayDone(appVault(ctx, uri)).picks(LocalDate.now()) } }.onSuccess { picks = it }
            val r = withContext(Dispatchers.IO) {
                runCatching { VaultWriter(ctx, uri).let { w -> w.listTaskLists().also { printedLog = w.printed(); stamps = w.ticks().associate { it.doneLine to it.at } } } }
            }
            r.onSuccess {
                tickStamps = stamps
                TicketMarks.looked(it, printedLog)
                TaskSnapshot.save(ctx, it)
                quickAlert = it.quickAlert
                // Only touch the lists when something changed, so an unchanged refresh doesn't redraw every row.
                if (tasks.toList() != it.open) { tasks.clear(); tasks.addAll(it.open) }
                if (ticked.toList() != it.done) { ticked.clear(); ticked.addAll(it.done) }
                loaded = true
                leaving.retainAll(it.open.toSet())
            }
                .onFailure { snack.showSnackbar("Couldn't read tasks: ${it.message}") }
        }
    }
    LaunchedEffect(vault) { reload() }
    // Something was added (or undone) from the ＋ sheet while Tasks was showing.
    LaunchedEffect(Unit) { snapshotFlow { VaultEdits.rev }.drop(1).collect { reload() } }

    fun guard(label: String, act: VaultWriter.() -> Unit) {
        val uri = vault ?: return
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).act() } }
            quickAlert = null; guardSheet = null
            reload()
            snack.showSnackbar(r.fold({ label }, { "Failed: ${it.message}" }))
        }
    }
    fun showGuard() {
        val uri = vault ?: return
        scope.launch {
            guardSheet = withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).quickCopies().firstOrNull { it.good }?.at } }.getOrNull() ?: 0L
        }
    }

    /**
     * Runs a task action from core ([TaskOps]) off the main thread, reloads, and offers its Undo.
     * [onFail] runs if the write failed; [afterUndo] after Undo has put things back.
     */
    fun change(
        op: (VaultWriter) -> TaskChange, onFail: () -> Unit = {}, afterUndo: () -> Unit = {},
        duration: SnackbarDuration = SnackbarDuration.Short,
    ) {
        val uri = vault ?: return
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { op(VaultWriter(ctx, uri)) } }
            r.onFailure { onFail() }
            reload()
            val c = r.getOrElse {
                snack.showSnackbar(if (it is TaskOps.NoneChanged) it.message.orEmpty() else "Failed: ${it.message}")
                return@launch
            }
            if (snack.showSnackbar(c.message, "Undo", duration = duration) == SnackbarResult.ActionPerformed) {
                withContext(Dispatchers.IO) { runCatching { c.undo(VaultWriter(ctx, uri)) } }
                afterUndo()
                reload()
            }
        }
    }

    /** Writes the tick, after the row has shown it. */
    fun complete(t: TaskItem) = change({ w -> TaskOps.complete(w, t, prefs.recurring) }, onFail = { leaving.remove(t) })

    /** Ticks [t] on screen at once; a second tap within the hold takes it back before anything is written. */
    fun tick(t: TaskItem) {
        if (t in leaving) return
        ticking.remove(t)?.let { it.cancel(); return }
        if (vault == null) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        ticking[t] = scope.launch {
            delay(1100)
            leaving.add(t)
            delay(320)
            ticking.remove(t)
            complete(t)
        }
    }

    fun untick(d: TickedTask) {
        val uri = vault ?: return
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).untickTask(d) } }
            reload()
            r.onFailure { snack.showSnackbar("Failed: ${it.message}") }
        }
    }

    fun save(t: TaskItem, text: String, due: LocalDate?, recurrence: String?, minutes: Int?, priority: Priority? = null) =
        change({ w -> TaskOps.edit(w, t, text, due, recurrence, minutes, priority) })

    fun remove(t: TaskItem) {
        if (vault == null) return
        leaving.add(t)
        change({ w -> TaskOps.remove(w, t) }, onFail = { leaving.remove(t) })
    }

    /** Gives [t] a new due date (null clears it), with Undo. */
    fun move(t: TaskItem, due: LocalDate?) {
        if (due == t.due) return
        change({ w -> TaskOps.move(w, t, due) })
    }

    /** Energy reshuffle: gives each task its new due date, sets today's energy to match, with one Undo for them all. */
    fun reshuffle(level: Reshuffle.Level, moves: List<Reshuffle.Move>) {
        reshuffling = false
        prefs.reshuffleLevel = level; reshuffled = level
        prefs.energy = when (level) { Reshuffle.Level.REST, Reshuffle.Level.LOW -> Energy.LOW; Reshuffle.Level.HALF -> Energy.MED; Reshuffle.Level.FULL -> Energy.HIGH }
        if (moves.isEmpty()) return
        change({ w -> TaskOps.reshuffle(w, moves) }, afterUndo = { prefs.reshuffleLevel = null; reshuffled = null }, duration = SnackbarDuration.Long)
    }

    /** Drag to a free gap (drag-to-slot-v1): due [date] at [start] for its estimate, with Undo. */
    fun plan(t: TaskItem, date: LocalDate, start: java.time.LocalTime) = change({ w -> TaskOps.plan(w, t, date, start) })

    /** Visual day: gives [t] a time today (keeping its length), or clears it. */
    fun setTime(t: TaskItem, time: java.time.LocalTime?) {
        val uri = vault ?: return
        val len = DayPlan.timeOf(t)?.let { java.time.Duration.between(it.start, it.end).toMinutes().toInt() } ?: DayPlan.minutes(t)
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).setTime(t, time, len) } }
            reload()
            r.onFailure { snack.showSnackbar("Failed: ${it.message}") }
        }
    }

    /** Multi-select actions (multiselect-swipes-v1): one Undo for all of them. */
    fun bulk(items: List<TaskItem>, op: (VaultWriter, List<TaskItem>) -> TaskChange) {
        selected.clear()
        if (items.isEmpty()) return
        change({ w -> op(w, items) })
    }
    fun bulkDue(items: List<TaskItem>, due: LocalDate) = bulk(items) { w, l -> TaskOps.bulkMove(w, l, due) }
    fun bulkPriority(items: List<TaskItem>, p: Priority) = bulk(items) { w, l -> TaskOps.bulkPriority(w, l, p) }
    fun bulkTag(items: List<TaskItem>, tag: String) = bulk(items) { w, l -> TaskOps.bulkTag(w, l, tag) }
    fun bulkDone(items: List<TaskItem>) = bulk(items) { w, l -> TaskOps.bulkDone(w, l, prefs.recurring) }
    fun bulkRemove(items: List<TaskItem>) = bulk(items) { w, l -> TaskOps.bulkRemove(w, l) }

    /** Print tickets for [items] (rail-in-tasks-v2): one per task, then the lists reload so the PRINTED marks show. */
    fun printTickets(items: List<TaskItem>) {
        val uri = vault ?: return
        if (items.isEmpty()) return
        scope.launch {
            val r = runCatching { TicketPrint.print(ctx, uri, items) }
            reload()
            snack.showSnackbar(r.fold({ TicketMarks.warning ?: if (it == 1) "Ticket printed. It's on the rail" else "$it tickets printed. They're on the rail" }, { "Couldn't print: ${it.message}" }))
        }
    }

    /** Mark printed (rail-skip-printed-v1): onto the rail with a ticket id, nothing printed. */
    fun markTickets(items: List<TaskItem>) {
        val uri = vault ?: return
        if (items.isEmpty()) return
        scope.launch {
            val r = runCatching { TicketPrint.mark(ctx, uri, items) }
            reload()
            snack.showSnackbar(r.fold({ TicketMarks.warning ?: if (it == 1) "Marked printed. It's on the rail" else "$it marked printed. They're on the rail" }, { "Couldn't mark it: ${it.message}" }))
        }
    }

    /** Skip (rail-skip-printed-v1): out of today's morning run and the Print bar, with Undo. */
    fun skipTicket(t: TaskItem) {
        PhoneSkips.skip(ctx, listOf(t))
        scope.launch {
            if (snack.showSnackbar("Skipped “${Tags.strip(t.text)}” for today", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed)
                PhoneSkips.unskip(ctx, listOf(t))
        }
    }

    /** What a swipe does, as set in Settings › Swipes. */
    fun swiped(t: TaskItem, c: SwipeChoice) {
        when (c) {
            SwipeChoice.DONE -> tick(t)
            SwipeChoice.RESCHEDULE -> rescheduling = t
            SwipeChoice.TOMORROW -> move(t, LocalDate.now().plusDays(1))
            SwipeChoice.TODAY -> move(t, LocalDate.now())
            SwipeChoice.PRIORITY -> flagging = listOf(t)
            SwipeChoice.FOCUS -> onStartFocus(t, Deck.minutes(t) ?: TaskViews.SHORT_MIN)
            SwipeChoice.PRINT -> printTickets(listOf(t))
            SwipeChoice.REMOVE -> remove(t)
            SwipeChoice.NOTHING -> {}
        }
    }

    /** A task row with the swipes chosen in Settings. Off while selecting. */
    @Composable
    fun Swiped(t: TaskItem, off: Boolean = false, content: @Composable () -> Unit) = SwipeRow(
        enabled = swipe && !off && !selecting && t !in ticking && t !in leaving,
        right = swipes.first, left = swipes.second, longLeft = swipes.third, onAction = { swiped(t, it) }, content = content
    )

    val today = LocalDate.now()
    val shown = tasks.filter { (note == null || it.path == note) && TaskViews.matches(it, tag, filter, query) && (billsHere || !Deck.isBill(it)) }
    // Today is today only (daily-flow-v2) and Later is the rest. Late tasks wait behind the slipped line. A search, or
    // a note's own tasks, looks at everything.
    val everything = note != null || query.isNotBlank()
    val full = Subtasks.nest(shown, tasks)
    fun withSteps(l: List<TaskItem>) = Subtasks.nest((l + l.flatMap { full.children[it].orEmpty() }).distinct(), tasks)
    // A bill that's late stays with today's, because sorting slipped tasks leaves bills out.
    fun isToday(t: TaskItem) = t.due == today || (Deck.isBill(t) && t.due?.isBefore(today) == true)
    val nested = when {
        everything -> full
        upcoming -> withSteps(full.top.filter { it.due?.isAfter(today) != false })
        else -> withSteps(shown.filter { isToday(it) })
    }
    val slipped = DayQueue.slipped(tasks, today).size
    // Due: day groups with flagged tasks first in each; Today is one list, your picks first. Priority: priority groups.
    val sections: List<TaskSection> = when {
        sort == TaskSort.PRIORITY -> TaskViews.priorityGroups(nested.top).map { (p, items) -> TaskSection("p-$p", p.title, items, priority = p) }
        everything || upcoming -> TaskViews.groups(nested.top, today).map { (g, items) -> TaskSection("g-$g", g.title, items, group = g) }
        nested.top.isEmpty() -> emptyList()
        else -> {
            val order = DayQueue.today(nested.top, picks, today)
            listOf(TaskSection("today", "", order + nested.top.filter { it !in order }, group = TaskGroup.TODAY))
        }
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        if (selecting) SelectBar(selected.size, onClose = { selected.clear() }, onAll = {
            (nested.top + nested.children.values.flatten()).forEach { if (it.raw !in selected) selected.add(it.raw) }
        }) else Row(
            Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Tasks", fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                // ⚡ Reshuffle (energy-reshuffle-v1) on Upcoming; after a reshuffle it shows today's level.
                if (upcoming) Text(
                    "⚡ " + (reshuffled?.label ?: "Reshuffle"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Amber,
                    modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(PrimaryTint)
                        .border(1.dp, Color(0xFF4A3B1E), RoundedCornerShape(999.dp)).clickable { reshuffling = true }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
                IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                    Icon(if (searching) Icons.Outlined.Close else Icons.Outlined.Search, "Search", tint = Muted)
                }
            }
        }
        // Today progress (rail-in-tasks-v2): done so far against what's left for today, as a thin bar.
        if (!selecting && view == TasksView.LIST) {
            val doneToday = ticked.count { it.done == today }
            val planned = doneToday + tasks.count { it.due == today && (billsHere || !Deck.isBill(it)) }
            if (planned > 0) Column(Modifier.padding(top = 4.dp, bottom = 10.dp)) {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Outline)) {
                    Box(Modifier.fillMaxWidth(doneToday.toFloat() / planned).fillMaxHeight().clip(CircleShape).background(Green))
                }
                Text("$doneToday of $planned done today", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp))
            }
        }
        ServerCopyBanner(onClick = onOpenSettings)
        // Bills moved to Hangar (where-things-live-v1): said once, then gone.
        if (!billsHere && !prefs.billsHintSeen) {
            var seen by remember { mutableStateOf(false) }
            if (!seen) Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp)).background(Surface1)
                .border(1.dp, Outline, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Bills live in Hangar now.", fontSize = 13.sp, color = Muted, modifier = Modifier.weight(1f))
                Text("Open Bills ›", fontSize = 13.sp, color = Primary, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).clickable { prefs.billsHintSeen = true; seen = true; onOpenBills() }.padding(horizontal = 6.dp, vertical = 4.dp))
                Text("✕", fontSize = 13.sp, color = Muted, modifier = Modifier.minimumInteractiveComponentSize().clip(CircleShape).clickable { prefs.billsHintSeen = true; seen = true }.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }
        TasksViewSwitch(view, views = views, onRail = tasks.count { TicketRail.railId(it.raw) != null }) {
            // Ideas and Explore are chips on Later, so they don't follow you back to Today.
            if (it != view && (tag == TaskViews.IDEA_TAG || tag == TaskViews.EXPLORE_TAG)) pickTag(null)
            view = it; prefs.tasksUpcoming = it == TasksView.UPCOMING; prefs.tasksChores = it == TasksView.CHORES; prefs.tasksBills = it == TasksView.BILLS; selected.clear()
        }
        if (upcoming && calendarHere) UpcomingModes(mode) { mode = it; prefs.laterMode = it.name }
        // What's listed, with Filter on the right.
        if (!chores && !billsView && !railView) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when { calendar -> "CALENDAR"; everything -> "FOUND"; upcoming -> "LATER"; else -> "TODAY" } + if (calendar) "" else " · ${nested.top.size}",
                fontSize = 12.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.2.sp, color = Muted, modifier = Modifier.weight(1f)
            )
            val active: String? = note?.let { VaultTasks.noteName(it) } ?: when (filter) {
                TaskFilter.WORK -> "Work"
                TaskFilter.PERSONAL -> "Personal"
                TaskFilter.SHORT -> "≤ ${TaskViews.SHORT_MIN}m"
                TaskFilter.URGENT -> "High+"
                else -> null
            } ?: tag ?: if (sort == TaskSort.PRIORITY && !calendar) "priority" else null
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, if (active != null) Primary else Outline, RoundedCornerShape(12.dp))
                    .clickable { filtering = true }.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Filter", fontSize = 13.sp, color = if (active != null) TextMain else Muted)
                if (active != null) Text(
                    active, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Primary, maxLines = 1,
                    modifier = Modifier.widthIn(max = 90.dp).clip(CircleShape).background(PrimaryTint).padding(horizontal = 6.dp)
                )
            }
        }
        // ! Ideas and ? Explore (capture-compact-v3): one tap to see just those.
        val ideaCount = tasks.count { TaskViews.IDEA_TAG in TaskViews.tags(it) }
        val exploreCount = tasks.count { TaskViews.EXPLORE_TAG in TaskViews.tags(it) }
        if (upcoming && !calendar && (ideaCount > 0 || exploreCount > 0)) Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (ideaCount > 0) MiniChip("! Ideas · $ideaCount", tag == TaskViews.IDEA_TAG, Amber) { pickTag(if (tag == TaskViews.IDEA_TAG) null else TaskViews.IDEA_TAG) }
            if (exploreCount > 0) MiniChip("? Explore · $exploreCount", tag == TaskViews.EXPLORE_TAG, Purple) { pickTag(if (tag == TaskViews.EXPLORE_TAG) null else TaskViews.EXPLORE_TAG) }
        }
        if (searching) OutlinedTextField(
            query, { query = it }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = fieldColors(),
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
        )
        if (filtering) ModalBottomSheet(onDismissRequest = { filtering = false }, containerColor = Bg) {
            Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 28.dp)) {
                Text("Filter", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 12.dp))
                // All, Work and Personal (with counts), the most used other tags, then short tasks.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // From a note in Vault: just that note's tasks until the chip is tapped.
                    if (note != null) AppChip(true, { onClearNote(); filtering = false }, { Text("✕ " + VaultTasks.noteName(note)) })
                    AppChip(tag == null && filter == null, { pickTag(null); pickFilter(null); filtering = false }, { Text("All") })
                    listOf(TaskFilter.WORK to Tags.WORK, TaskFilter.PERSONAL to Tags.PERSONAL).forEach { (f, chipTag) ->
                        val n = tasks.count { TaskViews.matches(it, null, f) && (billsHere || !Deck.isBill(it)) }
                        TagChip(chipTag, filter == f, onClick = { pickFilter(if (filter == f) null else f); filtering = false }, count = n)
                    }
                    TaskViews.topTags(tasks, 8).filter { it !in Tags.BUILT_IN }.forEach { t ->
                        TagChip(t, tag == t, onClick = { pickTag(if (tag == t) null else t); filtering = false }, count = tasks.count { t in TaskViews.tags(it) })
                    }
                    AppChip(filter == TaskFilter.SHORT, { pickFilter(if (filter == TaskFilter.SHORT) null else TaskFilter.SHORT); filtering = false },
                        { Text("≤ ${TaskViews.SHORT_MIN} min") })
                    val urgent = tasks.count { TaskViews.matches(it, null, TaskFilter.URGENT) && (billsHere || !Deck.isBill(it)) }
                    AppChip(filter == TaskFilter.URGENT, { pickFilter(if (filter == TaskFilter.URGENT) null else TaskFilter.URGENT); filtering = false }, {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PriorityFlag(Priority.MEDIUM)
                            Text("High+")
                            Text("$urgent", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted)
                        }
                    })
                }
                // Sort (priority-flags-v1), remembered like the filter.
                Text("SORT", fontSize = 12.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp, color = Muted, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppChip(sort == TaskSort.DUE, { pickSort(TaskSort.DUE); filtering = false }, { Text("📅 Due date") })
                    AppChip(sort == TaskSort.PRIORITY, { pickSort(TaskSort.PRIORITY); filtering = false }, { Text("! Priority") })
                }
                Text(
                    if (sort == TaskSort.PRIORITY) "Grouped by flag, earliest due first in each." else "Day groups, with flagged tasks at the top of each.",
                    fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 8.dp)
                )
            }
        }

        val calColours = sources.associate { it.id to hexColour(it.colour) } + (AppEvents.CAL_ID to hexColour(AppEvents.COLOUR))
        if (railView) {
            TicketRailScreen(vault, prefs, snack, null, onClearHandled = {}, embedded = true, onBack = {})
        } else if (chores) {
            ChoreRoomsView(vault, snack)
        } else if (billsView) {
            // Bills (four-fixes-v1): this month's bills with a tick for paid, the same card Upcoming used to carry.
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 16.dp)) {
                BillsMonthCard(TaskViews.billsMonth(tasks, ticked, today), true, {}, { addingBill = true }) { b -> complete(b.task) }
            }
        } else if (upcoming && mode == UpcomingMode.MONTH) {
            MonthView(month, { month = it }, pickedDay, { pickedDay = it }, shown, rangeEvents, birthdays, calColours,
                onTask = { editing = it }, onEvent = { openEvent = it }, onAdd = onAddOn)
        } else if (upcoming && mode == UpcomingMode.WEEK) {
            WeekView(weekOf, { weekOf = it }, shown, rangeEvents, calColours, now, onTask = { editing = it }, onEvent = { openEvent = it },
                onDay = { pickedDay = it; month = java.time.YearMonth.from(it); mode = UpcomingMode.MONTH; prefs.laterMode = mode.name })
        } else if (upcoming && dayView) {
            DayTimeline(shown, cal.flatMap { it.events }, (sources.associate { it.id to hexColour(it.colour) } + (AppEvents.CAL_ID to hexColour(AppEvents.COLOUR))), now) { t, time -> setTime(t, time) }
        } else if (calendar) {
            val events = cal.flatMap { it.events }
            UpcomingList(
                days = Upcoming.days(shown, events, now, Upcoming.LIST_DAYS), next = Upcoming.nextUp(events, now), now = now,
                colours = (sources.associate { it.id to hexColour(it.colour) } + (AppEvents.CAL_ID to hexColour(AppEvents.COLOUR))), names = sources.associate { it.id to it.name } + (AppEvents.CAL_ID to AppEvents.NAME),
                travel = travel, onFit = { fitting = it },
                // One week on the list (energy-reshuffle-v1); the second week is a line that opens Month.
                bottom = Upcoming.later(shown, events, today).takeIf { it.first + it.second > 0 }?.let { (e, t) ->
                    { LaterLine(e, t) { pickedDay = today.plusDays(Upcoming.LIST_DAYS.toLong()); month = java.time.YearMonth.from(pickedDay); mode = UpcomingMode.MONTH; prefs.laterMode = mode.name } }
                },
                onDrop = { t, d -> if (d.start != null) plan(t, d.date, d.start) else move(t, d.date) },
            ) { item, lifted ->
                val t = item.task
                AnimatedVisibility(t !in leaving, enter = EnterTransition.None, exit = shrinkVertically(tween(300)) + fadeOut(tween(250))) {
                    Swiped(t, off = lifted) {
                        AgendaTaskRow(t, item.late, ticked = t in ticking || t in leaving, onTick = { tick(t) }, onOpen = { editing = t }, at = item.at)
                    }
                }
            }
        } else {
        // Today lists all of today's ticks; a note or a search keeps the last few.
        val recent = when {
            everything -> TaskViews.recentDone(ticked.filter { note == null || it.path == note }, tickStamps)
            upcoming -> emptyList()
            else -> TaskViews.recentDone(ticked.filter { it.done == today }, tickStamps, max = 20)
        }
        LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState(), contentPadding = PaddingValues(bottom = if (selecting) 96.dp else 16.dp, top = 4.dp)) {
            quickAlert?.let { a ->
                item(key = "quick-guard") {
                    QuickGuardBanner(a, onFix = { guard("Steps put back under their task") { fixQuick() } },
                        onShow = { showGuard() }, onFine = { guard("OK, Quick Task as it is now is the new copy") { acceptQuick() } })
                }
            }
            // One line for everything late; Sort goes through them (daily-flow-v2).
            if (!everything && slipped > 0) item(key = "slipped") { SlippedRow(slipped, onSort = onOpenTriage) }
            if (sections.isEmpty() && loaded) item(key = "none") {
                Text(
                    when {
                        everything -> "Nothing found."
                        tag != null || filter != null -> "Nothing here with this filter on."
                        upcoming -> "Nothing lined up for later."
                        else -> "Nothing left for today. Later has the rest, and ＋ adds one."
                    }, fontSize = 14.sp, color = Muted, modifier = Modifier.padding(vertical = 14.dp)
                )
            }
            sections.forEach { s ->
                val g = s.group
                if (s.title.isNotEmpty()) item(key = "h-${s.key}") {
                    GroupHead(s.title, s.items.size.toString(), red = g == TaskGroup.OVERDUE, flag = s.priority,
                        action = if (g == TaskGroup.OVERDUE) "Sort ›" else null, onAction = onOpenTriage)
                }
                val items = s.items
                item(key = "c-${s.key}") {
                    ListCard(border = if (g == TaskGroup.OVERDUE) OverdueLine else Outline) {
                        items.forEachIndexed { i, t ->
                            AnimatedVisibility(
                                t !in leaving, enter = EnterTransition.None,
                                exit = shrinkVertically(tween(300)) + fadeOut(tween(250))
                            ) {
                                Column {
                                    if (i > 0) HorizontalDivider(color = Outline)
                                    val kids = nested.children[t].orEmpty()
                                    key(t.raw) { Swiped(t) {
                                    TaskRow(
                                        t, ticked = t in ticking || t in leaving, onTick = { tick(t) },
                                        onOpen = { if (selecting) toggleSelect(t) else editing = t },
                                        select = if (selecting) t.raw in selected else null,
                                        note = if (t.due == today && DayQueue.key(t) in picks) "your pick" else null,
                                        onLongPress = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); toggleSelect(t) },
                                        steps = kids.size, stepsOpen = t.raw in openSteps,
                                        onSteps = { if (prefs.subtasksInline) openSteps = if (t.raw in openSteps) openSteps - t.raw else openSteps + t.raw else stepsOf = t }
                                    ) {
                                        if (g == TaskGroup.TODAY || (g == null && t.due == today)) {
                                            if (TicketRail.railId(t.raw) == null) {
                                                Text("▤", fontSize = 16.sp, color = Muted,
                                                    modifier = Modifier.clip(CircleShape).clickable { printTickets(listOf(t)) }.padding(horizontal = 10.dp, vertical = 8.dp))
                                            }
                                            (Deck.minutes(t) ?: TaskViews.SHORT_MIN).let { m -> StartPill(m) { onStartFocus(t, m) } }
                                        } else {
                                            t.due?.let { DuePill(it) { rescheduling = t } }
                                                ?: Text("＋ date", fontSize = 12.sp, color = Muted, modifier = Modifier.clickable { rescheduling = t })
                                        }
                                    }
                                    } }
                                    // Its steps (Break it down), folded out underneath when opened.
                                    if (prefs.subtasksInline && t.raw in openSteps) kids.forEach { c ->
                                        AnimatedVisibility(
                                            c !in leaving, enter = EnterTransition.None,
                                            exit = shrinkVertically(tween(300)) + fadeOut(tween(250))
                                        ) {
                                            key(c.raw) { Swiped(c) {
                                                TaskRow(
                                                    c, ticked = c in ticking || c in leaving, onTick = { tick(c) }, sub = true,
                                                    onOpen = { if (selecting) toggleSelect(c) else editing = c },
                                                    select = if (selecting) c.raw in selected else null,
                                                    onLongPress = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); toggleSelect(c) },
                                                ) {
                                                    Deck.minutes(c)?.let { m -> StartPill(m) { onStartFocus(c, m) } }
                                                }
                                            } }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // Print N not on the rail (rail-in-tasks-v2): today's and late tasks that have no ticket yet.
            if (!everything && !upcoming) {
                val unprinted = TicketRail.morningRun(PhoneSkips.without(ctx, Places.forBills(tasks.toList(), places)), today)
                if (unprinted.isNotEmpty()) item(key = "print") {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp).clip(RoundedCornerShape(12.dp)).background(PaperTint)
                            .border(1.dp, Paper.copy(alpha = 0.5f), RoundedCornerShape(12.dp)).clickable { printTickets(unprinted) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("▤", color = Paper, fontSize = 16.sp, modifier = Modifier.padding(end = 10.dp))
                        Text("Print ${unprinted.size} not on the rail", color = Paper, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text("Print ›", color = Paper, fontSize = 13.sp)
                    }
                }
            }
            if (recent.isNotEmpty()) {
                item(key = "h-done") { if (everything) GroupHead("Completed", "last ${recent.size}", muted = true) else GroupHead("Done", "${recent.size}", muted = true) }
                item(key = "c-done") {
                    ListCard {
                        recent.forEachIndexed { i, d ->
                            if (i > 0) HorizontalDivider(color = Outline)
                            TickedRow(d) { untick(d) }
                        }
                    }
                }
            }
        }
        }
    }

    // The action bar (multiselect-swipes-v1): each action covers every selected task, then select mode ends.
    if (selecting && !calendar && !railView) {
        val picked = (tasks.toList()).filter { it.raw in selected }
        BulkActionBar(Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp)) { a ->
            val today = LocalDate.now()
            when (a) {
                BulkAction.TODAY -> bulkDue(picked, today)
                BulkAction.TOMORROW -> bulkDue(picked, today.plusDays(1))
                BulkAction.DATE -> bulkDate = picked
                BulkAction.FLAG -> flagging = picked
                BulkAction.TAG -> tagging = picked
                BulkAction.PRINT -> { selected.clear(); printTickets(picked) }
                BulkAction.MARK -> { selected.clear(); markTickets(picked) }
                BulkAction.DONE -> bulkDone(picked)
                BulkAction.REMOVE -> removingAll = picked
            }
        }
    }
    }

    bulkDate?.let { items ->
        PickDateDialog(LocalDate.now().plusDays(1), onPick = { d -> bulkDate = null; if (d != null) bulkDue(items, d) }, onDismiss = { bulkDate = null })
    }
    flagging?.let { items ->
        PrioritySheet(items.size, items.singleOrNull()?.let { Priority.of(it) }, onPick = { p ->
            flagging = null
            if (items.size == 1 && !selecting) save(items[0], items[0].text, items[0].due, items[0].recurrence, Deck.minutes(items[0]), p) else bulkPriority(items, p)
        }, onDismiss = { flagging = null })
    }
    tagging?.let { items ->
        BulkTagSheet(items.size, tagData, onPick = { tag -> tagging = null; bulkTag(items, tag) }, onDismiss = { tagging = null })
    }
    removingAll?.let { items ->
        AlertDialog(
            onDismissRequest = { removingAll = null }, containerColor = Surface1,
            title = { Text("Remove ${TaskOps.plural(items.size)}?") },
            text = { Text("They come out of their notes. You can undo straight after.", color = Muted) },
            confirmButton = { TextButton(onClick = { removingAll = null; bulkRemove(items) }) { Text("Remove", color = Warn) } },
            dismissButton = { TextButton(onClick = { removingAll = null }) { Text("Cancel", color = Muted) } },
        )
    }

    if (reshuffling) ReshuffleSheet(
        tasks.filter { it.due != null }, prefs.reshuffleUsual, reshuffled ?: Reshuffle.Level.HALF,
        onMove = { l, m -> reshuffle(l, m) }, onDismiss = { reshuffling = false }
    )
    rescheduling?.let { t ->
        RescheduleSheet(t, tasks, cal.flatMap { it.events }, onMove = { d -> rescheduling = null; move(t, d) }, onDismiss = { rescheduling = null })
    }
    fitting?.let { g ->
        FitTaskSheet(g, shown, onPick = { t -> fitting = null; plan(t, g.start.toLocalDate(), g.start.toLocalTime()) }, onDismiss = { fitting = null })
    }

    var asks by remember { mutableStateOf<List<CalendarAsk>>(emptyList()) }
    LaunchedEffect(openEvent) {
        val uri = vault ?: return@LaunchedEffect
        if (openEvent?.calendarId != AppEvents.CAL_ID) return@LaunchedEffect
        asks = runCatching { VaultMirror.load(ctx, uri, { asks = it }) { v -> InboxSort.calendar(v) } }.getOrDefault(emptyList())
    }
    openEvent?.let { e ->
        val own = e.calendarId == AppEvents.CAL_ID
        EventSheet(
            e, if (own) AppEvents.NAME else sources.firstOrNull { it.id == e.calendarId }?.name ?: "Calendar",
            (sources.associate { it.id to hexColour(it.colour) } + (AppEvents.CAL_ID to hexColour(AppEvents.COLOUR)))[e.calendarId] ?: Purple, own,
            onDismiss = { openEvent = null },
            onDelete = { editEvent(e) { null } },
            onMove = { d -> editEvent(e) { it.copy(date = d) } },
            onSave = { title, place, note -> editEvent(e) { it.copy(title = title, place = place, note = note) } },
            proton = InboxSort.calendarStatus(asks, AppEvents.askId(e)),
            onProton = {
                val uri = vault
                if (uri != null) scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching {
                            val v = appVault(ctx, uri)
                            val own = AppEvents.load(v).firstOrNull { it.toCal() == e } ?: error("Couldn't find it in Events.md")
                            InboxSort.askCalendar(v, AppEvents.ask(own))
                            InboxSort.calendar(v)
                        }
                    }
                    r.onSuccess { asks = it }.onFailure { snack.showSnackbar("Couldn't send it: ${it.message}") }
                }
            },
        )
    }
    editing?.let { t ->
        EditTaskSheet(
            t, tagData, vault,
            onSave = { text, due, rule, minutes, priority -> editing = null; save(t, text, due, rule, minutes, priority) },
            onRemove = { editing = null; remove(t) },
            onDismiss = { editing = null },
            onBreakDown = { editing = null; breaking = t },
            steps = vault?.let { StepOps(ctx, it, t) },
            onSnack = { m -> scope.launch { snack.showSnackbar(m) } },
            onPrintTicket = ({
                editing = null
                val uri = vault
                if (uri != null) scope.launch {
                    val r = runCatching { TicketPrint.print(ctx, uri, listOf(t)) }
                    reload()
                    snack.showSnackbar(r.fold({ TicketMarks.warning ?: "Ticket printed. It's on the rail" }, { "Couldn't print: ${it.message}" }))
                }
            }),
            onMarkPrinted = { editing = null; markTickets(listOf(t)) },
            onSkip = { editing = null; skipTicket(t) },
        )
    }
    breaking?.let { t -> BreakdownSheet(t, vault, prefs, snack, onDone = { breaking = null; reload() }) }
    val qa = quickAlert
    if (addingBill) AddBillSheet(Bills.suggestions(tasks, ticked), onAdd = { text, due ->
        addingBill = false
        val uri = vault
        if (uri != null) scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).addTask(text, due.toString()) } }
            reload()
            snack.showSnackbar(r.fold({ "Bill added" }, { "Couldn't add the bill: ${it.message}" }))
        }
    }, onDismiss = { addingBill = false })

    if (guardSheet != null && qa != null) QuickGuardSheet(qa, guardSheet?.takeIf { it > 0 },
        onFix = { guard("Steps put back under their task") { fixQuick() } },
        onRestore = { guardSheet = null; onOpenGuardBackups() },
        onDismiss = { guardSheet = null })
    // Subtasks as a pop-up sheet (subtasks-popout-v1 B): the task's steps, Start next step and Add steps.
    stepsOf?.let { p ->
        val steps = Subtasks.nest(tasks.toList(), tasks.toList()).children[p].orEmpty()
        ModalBottomSheet(onDismissRequest = { stepsOf = null }, containerColor = Bg) {
            Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 28.dp)) {
                Text(TaskViews.plainText(p), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull(TaskViews.tags(p).firstOrNull(), "${steps.size} step${if (steps.size == 1) "" else "s"} left").joinToString(" · "),
                    fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                )
                if (steps.isNotEmpty()) ListCard {
                    steps.forEachIndexed { i, c ->
                        if (i > 0) HorizontalDivider(color = Outline)
                        TaskRow(c, ticked = c in ticking || c in leaving, onTick = { tick(c) }, onOpen = { stepsOf = null; editing = c }) {
                            Deck.minutes(c)?.let { m -> Text(TaskRules.minutesLabel(m), fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted) }
                        }
                    }
                }
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    steps.firstOrNull { it !in ticking && it !in leaving }?.let { first ->
                        val m = Deck.minutes(first) ?: TaskViews.SHORT_MIN
                        DeckButton("▶ Start next step", primary = true, modifier = Modifier.weight(1f)) { stepsOf = null; onStartFocus(first, m) }
                    }
                    DeckButton("🌶 Add steps", primary = false, modifier = Modifier.weight(1f)) { stepsOf = null; breaking = p }
                }
            }
        }
    }
}

/** A group's bold title, its count bubble and a hairline to the edge. Overdue is red. */
@Composable
private fun GroupHead(
    title: String, count: String, red: Boolean = false, muted: Boolean = false, action: String? = null, onAction: () -> Unit = {},
    flag: Priority? = null,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        flag?.let { PriorityFlag(it) }
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = when { red -> Warn; muted -> Muted; else -> TextMain })
        Text(
            count, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = if (red) Warn else Muted,
            modifier = Modifier.clip(CircleShape).background(if (red) OverdueTint else Surface2).padding(horizontal = 8.dp, vertical = 1.dp)
        )
        HorizontalDivider(Modifier.weight(1f), color = Outline)
        if (action != null) Text(action, fontSize = 12.5.sp, color = Primary, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(4.dp))
    }
}

/** One group on the Tasks list: a due-date group, or a priority group when sorting by priority. */
private data class TaskSection(
    val key: String, val title: String, val items: List<TaskItem>, val group: TaskGroup? = null, val priority: Priority? = null,
)
