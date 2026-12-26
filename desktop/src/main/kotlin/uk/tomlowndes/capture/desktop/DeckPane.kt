package uk.tomlowndes.capture.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.tomlowndes.capture.CalEvent
import uk.tomlowndes.capture.DayPlan
import uk.tomlowndes.capture.Journal
import uk.tomlowndes.capture.JournalEntry
import uk.tomlowndes.capture.JournalFacts
import uk.tomlowndes.capture.JournalKind
import uk.tomlowndes.capture.JournalPrompt
import uk.tomlowndes.capture.Mood
import uk.tomlowndes.capture.Priority
import uk.tomlowndes.capture.Routines
import uk.tomlowndes.capture.Deck
import uk.tomlowndes.capture.DayDone
import uk.tomlowndes.capture.DeckConfig
import uk.tomlowndes.capture.DeckLayout
import uk.tomlowndes.capture.FlightNotes
import uk.tomlowndes.capture.FocusSession
import uk.tomlowndes.capture.HabitDay
import uk.tomlowndes.capture.Habits
import uk.tomlowndes.capture.HabitsNote
import uk.tomlowndes.capture.HomeCard
import uk.tomlowndes.capture.Jobs
import uk.tomlowndes.capture.IdeaSummary
import uk.tomlowndes.capture.ReadNote
import uk.tomlowndes.capture.TaskItem
import uk.tomlowndes.capture.TaskViews
import uk.tomlowndes.capture.WeatherSummary
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import uk.tomlowndes.capture.greeting
import uk.tomlowndes.capture.duePhrase

private const val OWNER = "Tom"
private const val SHORT_MIN = TaskViews.SHORT_MIN

/** A focus timer started from Next step. [pausedLeft] is set while paused; [asking] once it's finished. */
data class FocusRun(val task: TaskItem, val minutes: Int, val endsAt: Long, val pausedLeft: Long? = null, val asking: Boolean = false) {
    fun left(now: Long = System.currentTimeMillis()) = pausedLeft ?: (endsAt - now).coerceAtLeast(0)
}

/**
 * Cards the desktop Deck shows, and which column each starts in (windows-catchup-v1). Plan today and Mood live in the
 * Now line; Stuck? is a button on Next step. Dragging a card across (deck-drag-v1) keeps its column in [Prefs.deckLeft].
 */
private val LEFT = setOf(HomeCard.NEXT_STEP, HomeCard.CHORES, HomeCard.TOP_TASKS, HomeCard.HABITS, HomeCard.SPEND)
private val RIGHT = setOf(HomeCard.TODAY, HomeCard.WEATHER, HomeCard.PROJECTS, HomeCard.READ_LATER, HomeCard.ROUTINES, HomeCard.HIGHLIGHTS, HomeCard.READING, HomeCard.JOBS, HomeCard.INBOX)

private data class DeckData(
    val tasks: List<TaskItem> = emptyList(),
    val project: IdeaSummary? = null,
    val unread: Int = 0,
    val layout: DeckLayout = DeckLayout(),
    val focusMin: Int = 0,
    val habits: HabitsNote? = null,
    val routines: Int = 0,
    val jobs: Int = 0,
    val events: List<CalEvent> = emptyList(),
    val dayDone: DayDone = DayDone(),
    val journalDone: Boolean = false,
    val chores: List<uk.tomlowndes.capture.Chore> = emptyList(),
    val passages: List<uk.tomlowndes.capture.Passage> = emptyList(),
    val recent: List<uk.tomlowndes.capture.VaultNote> = emptyList(),
)

/** Flight Deck on Windows: the phone's home cards in two columns, from the same vault and card settings. */
@Composable
fun DeckPane(state: AppState) {
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf(DeckData()) }
    var weather by remember { mutableStateOf<WeatherSummary?>(null) }
    var later by remember { mutableStateOf(state.prefs.laterToday) }
    var showStrip by remember { mutableStateOf(state.prefs.weatherStrip) }
    var managing by remember { mutableStateOf(false) }
    var nowIndex by remember { mutableStateOf(0) }
    var planning by remember { mutableStateOf<Boolean?>(null) }
    var splitting by remember { mutableStateOf<TaskItem?>(null) }
    var stuck by remember { mutableStateOf(false) }
    var energy by remember { mutableStateOf("Med") }
    var leftSet by remember {
        mutableStateOf(state.prefs.deckLeft?.mapNotNull { n -> HomeCard.values().firstOrNull { it.name == n } }?.toSet() ?: LEFT)
    }
    var passageIdx by remember { mutableStateOf(0) }
    var talking by remember { mutableStateOf<TaskItem?>(null) }
    var snoozed by remember { mutableStateOf(state.prefs.talkSnoozed) }
    // Stage 3: What helps you (first week of the month) and Learn.
    var helps by remember { mutableStateOf<uk.tomlowndes.capture.MonthPatterns?>(null) }
    var helpsOpen by remember { mutableStateOf(false) }
    var learnOpen by remember { mutableStateOf(false) }
    // Stage 4: the email digest from the box, and spend from receipts.
    var inbox by remember { mutableStateOf<DeskInbox?>(null) }
    var mailOpen by remember { mutableStateOf<List<uk.tomlowndes.capture.Mail>?>(null) }
    var spend by remember { mutableStateOf<Pair<uk.tomlowndes.capture.MonthSpend, uk.tomlowndes.capture.MonthSpend>?>(null) }
    var stageFour by remember { mutableStateOf(0) }
    LaunchedEffect(state.vault, state.changes, stageFour) {
        inbox = withContext(Dispatchers.IO) { runCatching { loadDeskInbox(state) }.getOrNull() }
        state.inboxOpen = inbox?.open(LocalDate.now())?.size ?: 0
        spend = withContext(Dispatchers.IO) { runCatching { loadDeskSpend(state, LocalDate.now()) }.getOrNull() }
    }
    LaunchedEffect(state.vault, learnOpen) {
        if (learnOpen) return@LaunchedEffect
        val day = LocalDate.now()
        if (helps == null && uk.tomlowndes.capture.Patterns.showCard(day) && state.prefs.helpsClosed != uk.tomlowndes.capture.Patterns.lastMonth(day).toString())
            helps = withContext(Dispatchers.IO) { runCatching { loadOrMakePatterns(state, day) }.getOrNull() }
    }
    var dataLoaded by remember { mutableStateOf(false) }
    // A Hangar tile (Habits, Learn, Plan today) asked for one of the Deck's dialogs.
    LaunchedEffect(state.deckRequest, dataLoaded) {
        if (!dataLoaded) return@LaunchedEffect
        when (state.deckRequest) {
            "habits" -> managing = true
            "learn" -> learnOpen = true
            "plan" -> planning = DayPlan.isEvening(LocalDateTime.now())
            else -> return@LaunchedEffect
        }
        state.deckRequest = null
    }
    val drag = remember { DeckDrag() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val keys = remember { FocusRequester() }
    var earlierOpen by remember { mutableStateOf(state.prefs.earlierOpenOn == LocalDate.now().toString()) }

    fun reload() = scope.launch {
        val v = state.vault ?: return@launch
        data = state.io("Couldn't read the vault") {
            DeckData(
                tasks = runCatching { state.writer()!!.listTasks() }.getOrDefault(emptyList()),
                project = runCatching { state.ideaStore()!!.list().firstOrNull { it.status.lowercase() == "active" } }.getOrNull(),
                unread = runCatching { ReadNote.unread(state.readStore()!!.inbox()).first }.getOrDefault(0),
                layout = runCatching { DeckConfig.load(v) }.getOrDefault(DeckLayout()),
                dayDone = runCatching { DeckConfig.loadDayDone(v) }.getOrDefault(DayDone()),
                focusMin = runCatching { FlightNotes.loadToday(v).sumOf { it.minutes } }.getOrDefault(0),
                habits = runCatching { Habits.load(v) }.getOrNull(),
                routines = runCatching { Routines.load(v).size }.getOrDefault(0),
                jobs = runCatching { Jobs.list(v).count { !it.closed } }.getOrDefault(0),
                events = runCatching { DesktopCalendar.load(v).second }.getOrDefault(emptyList()),
                journalDone = runCatching { Journal.written(v, LocalDate.now()) }.getOrDefault(false),
                chores = runCatching { uk.tomlowndes.capture.Chores.load(v) }.getOrDefault(emptyList()),
                passages = runCatching { uk.tomlowndes.capture.Highlights.forDay(v, LocalDate.now()) }.getOrDefault(emptyList()),
                recent = runCatching { state.writer()!!.allNotes().sortedByDescending { it.modified }.take(4) }.getOrDefault(emptyList()),
            )
        } ?: return@launch
        dataLoaded = true
    }
    LaunchedEffect(state.vault, state.changes) { reload() }
    LaunchedEffect(state.changes) {
        weather = state.io { DesktopWeather.today(state.prefs) }
    }

    fun tick(t: TaskItem) = scope.launch {
        val c = state.io { state.writer()!!.completeTask(t, state.prefs.recurring) } ?: return@launch
        reload()
        state.offerUndo("Task completed") { state.io { state.writer()!!.restoreTask(t, c) }; reload() }
    }

    /** From your reading: Keep copies it to Highlights; either way it won't come back on any device. */
    fun passageSeen(p: uk.tomlowndes.capture.Passage, keep: Boolean) {
        val v = state.vault ?: return
        passageIdx++
        scope.launch {
            state.io("Couldn't save it") {
                if (keep) uk.tomlowndes.capture.Highlights.keep(v, p, LocalDate.now())
                uk.tomlowndes.capture.HighlightsSeen.add(v, listOf(uk.tomlowndes.capture.Highlights.key(p)))
            } ?: return@launch
            if (keep) state.say("Kept in Highlights")
        }
    }

    fun changeHabits(f: (HabitDay) -> HabitDay) {
        val v = state.vault ?: return
        val today = LocalDate.now()
        data.habits?.let { n -> data = data.copy(habits = n.copy(days = n.days + (today to f(n.day(today))))) }
        scope.launch {
            state.io { Habits.update(v, today, f) }
            state.io { Habits.load(v) }?.let { data = data.copy(habits = it) }
        }
    }

    fun finishFocus(run: FocusRun) = scope.launch {
        val v = state.vault ?: return@launch
        val spent = ((run.minutes * 60_000L - run.left()) / 60_000L).toInt().coerceAtLeast(1)
        state.focus = run.copy(pausedLeft = 0, asking = true)
        state.io("Couldn't write the focus log") { FlightNotes.logFocus(v, FocusSession(LocalDateTime.now(), run.task.text, spent)) }
        reload()
    }

    fun write(msg: String? = null, f: uk.tomlowndes.capture.VaultWriter.() -> Unit) = scope.launch {
        state.io { state.writer()!!.f() } ?: return@launch
        reload()
        msg?.let { state.say(it) }
    }

    /** Plan today / Shut down done: tell the vault too, so the phone stops asking. */
    fun markDone(f: (uk.tomlowndes.capture.Vault) -> Unit) = scope.launch {
        val v = state.vault ?: return@launch
        state.io { f(v) }
    }

    // Same Now / Then / Late queue as the phone (v2). Late tasks never jump the queue.
    val today = LocalDate.now()
    val queue = uk.tomlowndes.capture.DayQueue.of(data.tasks, data.dayDone.picks(today), today, later, if (stuck) SHORT_MIN else null)
    val next = queue.now
    val top = queue.then.take(2)
    val visible = data.layout.visible(lowEnergy = false)

    @Composable
    fun Show(card: HomeCard) {
        when (card) {
            HomeCard.NEXT_STEP -> NextStepCard(
                next, state.focus,
                onStart = { t, m -> state.focus = FocusRun(t, m, System.currentTimeMillis() + m * 60_000L) },
                onLater = { t -> later = later + t.raw; state.prefs.laterToday = later },
                onDone = { t -> tick(t) },
                onPause = { r -> state.focus = if (r.pausedLeft != null) r.copy(endsAt = System.currentTimeMillis() + r.pausedLeft, pausedLeft = null) else r.copy(pausedLeft = r.left()) },
                onFinish = { finishFocus(it) },
                onAnswer = { r, done -> state.focus = null; if (done && r.task.raw.isNotEmpty()) tick(r.task) },
                stuck = stuck, onSplit = { splitting = it }, onStuck = { stuck = !stuck },
            )
            HomeCard.TODAY -> DeckCard {
                val todays = data.events.filter { it.on(today) }
                val done = todays.count { it.isPast(LocalDateTime.now()) }
                CardHead("Today", if (data.events.isEmpty()) "calendar from the phone" else "${todays.size} events" + (if (done > 0) " · $done done" else ""))
                TodayRows(
                    data.events, earlierOpen,
                    onToggleEarlier = { earlierOpen = !earlierOpen; state.prefs.earlierOpenOn = if (earlierOpen) today.toString() else "" }
                )
            }
            HomeCard.ROUTINES -> if (data.routines > 0) RowCard("🔁 Routines", "${data.routines} ›") { state.tab = Tab.ROUTINES }
            HomeCard.HIGHLIGHTS -> JournalCard(state, data.events.count { it.on(today) }, data.journalDone) { reload() }
            HomeCard.TOP_TASKS -> if (top.isNotEmpty()) TopTasksCard(top, ::tick) { state.tab = Tab.TASKS }
            HomeCard.HABITS -> data.habits?.let { HabitsCard(it, ::changeHabits) { managing = true } }
            HomeCard.WEATHER -> {
                val w = weather
                if (w != null) WeatherCard(w, showStrip) { showStrip = !showStrip; state.prefs.weatherStrip = showStrip }
                else if (state.prefs.weatherLatLon == null) RowCard("📍 Weather", "Set your town ›") { state.tab = Tab.SETTINGS }
            }
            HomeCard.PROJECTS -> data.project?.let { p -> ProjectCard(p) { state.openProjects(p.title) } }
            HomeCard.READ_LATER -> RowCard("Read it later", "${data.unread} ›") { state.tab = Tab.READ }
            HomeCard.JOBS -> if (data.jobs > 0) RowCard("💼 Jobs", "${data.jobs} open ›") { state.tab = Tab.JOBS }
            HomeCard.CHORES -> uk.tomlowndes.capture.Chores.due(data.chores, today).takeIf { it.isNotEmpty() }?.let { due ->
                ChoresCard(due.take(3), today, due.size, onDone = { c -> choreDone(state, c) { reload() } }) { state.tab = Tab.CHORES }
            }
            HomeCard.READING -> data.passages.getOrNull(passageIdx)?.let { p ->
                ReadingCard(p, onOpen = { state.openArticle(p.ref) }, onKeep = { passageSeen(p, true) }, onNext = { passageSeen(p, false) })
            }
            HomeCard.INBOX -> inbox?.let { InboxDeckCard(state, it) { m -> mailOpen = m } }
            HomeCard.SPEND -> spend?.let { (now, last) -> SpendDeckCard(state, now, last) { stageFour++ } }
            else -> Unit
        }
    }

    fun shows(card: HomeCard): Boolean = when (card) {
        HomeCard.NEXT_STEP, HomeCard.TODAY, HomeCard.READ_LATER -> true
        HomeCard.HIGHLIGHTS -> true
        HomeCard.ROUTINES -> data.routines > 0
        HomeCard.TOP_TASKS -> top.isNotEmpty()
        HomeCard.HABITS -> data.habits != null
        // Weather sits full width above the columns now.
        HomeCard.WEATHER -> false
        // Inbox and Projects moved into Hangar (hangar-dock-v2, hangar-windows-v1).
        HomeCard.PROJECTS -> false
        HomeCard.JOBS -> data.jobs > 0
        HomeCard.CHORES -> uk.tomlowndes.capture.Chores.due(data.chores, today).isNotEmpty()
        HomeCard.READING -> passageIdx < data.passages.size
        HomeCard.INBOX -> false
        HomeCard.SPEND -> spend?.first?.receipts?.isNotEmpty() == true
        else -> false
    }
    val shown = visible.filter { (it in LEFT || it in RIGHT) && shows(it) }
    val leftCards = shown.filter { it in leftSet }
    val rightCards = shown.filter { it !in leftSet }
    drag.columns = leftCards to rightCards

    fun saveLayout(layout: DeckLayout, left: Set<HomeCard>) {
        data = data.copy(layout = layout)
        leftSet = left
        state.prefs.deckLeft = left.map { it.name }.toSet()
        val v = state.vault ?: return
        scope.launch { state.io("Couldn't save the card order") { DeckConfig.save(v, layout) } }
    }

    /** Drop (deck-drag-v1): the order goes to the vault so the phone follows; the column stays on this PC. */
    fun drop() {
        val card = drag.card ?: return
        val spot = drag.target
        drag.stop()
        if (spot == null) return
        val dest = (if (spot.left) leftCards else rightCards).filter { it != card }
        val oldLayout = data.layout
        val oldLeft = leftSet
        val layout = oldLayout.placed(card, dest.getOrNull(spot.index), dest)
        val left = if (spot.left) oldLeft + card else oldLeft - card
        if (layout == oldLayout && left == oldLeft) return
        saveLayout(layout, left)
        state.offerUndo("Deck order saved · phone too") { saveLayout(oldLayout, oldLeft) }
    }

    if (managing) ManageHabitsDialog(state) { managing = false; reload() }
    if (helpsOpen) helps?.let { p -> HelpsDialog(state, p) { helpsOpen = false } }
    if (learnOpen) LearnDialog(state) { learnOpen = false }
    mailOpen?.let { m -> MailDialog(state, m) { mailOpen = null; stageFour++ } }
    talking?.let { t ->
        TalkDialog(state, t) {
            talking = null
            snoozed = uk.tomlowndes.capture.TalkThrough.snooze(snoozed, t, today); state.prefs.talkSnoozed = snoozed; reload()
        }
    }
    planning?.let { evening ->
        PlanDialog(
            data.tasks, data.events, evening,
            onPlan = { chosen -> planning = null; state.prefs.plannedOn = today.toString(); markDone { DeckConfig.markPlanned(it, today) }; write("Planned ${chosen.size} for today") { chosen.filter { it.due != today }.forEach { rescheduleTask(it, today) } } },
            onMove = { t, d -> write { rescheduleTask(t, d) } },
            onDrop = { t -> write { cancelTask(t, today) } },
            onShutDown = { planning = null; state.prefs.shutDownOn = today.toString(); markDone { DeckConfig.markShutDown(it, today) } },
            onDismiss = { planning = null },
            onWeekly = { planning = null; state.tab = Tab.WEEKLY },
        )
    }
    splitting?.let { t ->
        BreakdownDialog(t, onSave = { steps -> splitting = null; write("Added ${steps.size} steps") { addSubtasks(t, steps) } }, onDismiss = { splitting = null })
    }
    val nowDt = LocalDateTime.now()
    val nowItems = buildList {
        if (HomeCard.PLAN !in data.layout.hidden) {
            val left = DayPlan.leftToday(data.tasks, today).size
            if (DayPlan.isMorning(nowDt) && state.prefs.plannedOn != today.toString() && !data.dayDone.planned(today))
                add(NowItem.Line("☀ Plan today · pick your top ${DayPlan.PICK_MAX}", "Plan ›") { planning = false })
            else if (DayPlan.isEvening(nowDt) && state.prefs.shutDownOn != today.toString() && !data.dayDone.shutDown(today) && (left > 0 || today.dayOfWeek == java.time.DayOfWeek.SUNDAY))
                add(NowItem.Line(if (left > 0) "🌙 Shut down · $left still open" else "🌙 Shut down · weekly review", "Start ›") { planning = true })
        }
        if (HomeCard.MOOD !in data.layout.hidden && data.habits?.let { Mood.ask(it, today, nowDt.hour) } == true)
            add(NowItem.Mood { n -> changeHabits { Mood.set(it, n) } })
    }

    Box(
        Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }
            .focusRequester(keys).focusable()
            .onPreviewKeyEvent { e -> if (e.key == Key.Escape && e.type == KeyEventType.KeyDown && drag.card != null) { drag.stop(); true } else false }
    ) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 26.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(today.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)).uppercase(Locale.UK), color = Faint, fontSize = 12.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp)
                H1("Deck", 28)
            }
            weather?.takeIf { HomeCard.WEATHER !in data.layout.hidden }?.let { w ->
                Text("${w.high}° ${w.headline}", fontSize = 13.sp, color = Muted, modifier = Modifier.padding(end = 10.dp)
                    .clip(CircleShape).background(Surface1).border(1.dp, Outline, CircleShape)
                    .hand().clickable { showStrip = !showStrip; state.prefs.weatherStrip = showStrip }
                    .padding(horizontal = 12.dp, vertical = 8.dp))
            }
            Row(Modifier.clip(CircleShape).background(Surface1).border(1.dp, Outline, CircleShape).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                listOf("Low", "Med", "High").forEach { e ->
                    val on = energy == e
                    Text(e, fontSize = 12.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (on) OnPrimary else Muted,
                        modifier = Modifier.clip(CircleShape).background(if (on) Primary else Color.Transparent).hand().clickable { energy = e }.padding(horizontal = 10.dp, vertical = 6.dp))
                }
            }
        }
        if (HomeCard.BRIEF !in data.layout.hidden) Box(Modifier.padding(top = 12.dp)) { BriefDeckButton(state) }
        UpdateBanner(state)
        CapBannerDesk(state)
        NowBar(nowItems, nowIndex) { nowIndex++ }
        if (showStrip) weather?.let { Box(Modifier.padding(bottom = 12.dp, top = 8.dp)) { WeatherCard(it, showStrip) { showStrip = false; state.prefs.weatherStrip = false } } }

        val thenShow = if (energy == "High") 3 else 2
        val queueLeft: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                NextStepCard(
                    next, state.focus,
                    onStart = { t, m -> state.focus = FocusRun(t, m, System.currentTimeMillis() + m * 60_000L) },
                    onLater = { t -> later = later + t.raw; state.prefs.laterToday = later },
                    onDone = { t -> tick(t) },
                    onPause = { r -> state.focus = if (r.pausedLeft != null) r.copy(endsAt = System.currentTimeMillis() + r.pausedLeft, pausedLeft = null) else r.copy(pausedLeft = r.left()) },
                    onFinish = { finishFocus(it) },
                    onAnswer = { r, done -> state.focus = null; if (done && r.task.raw.isNotEmpty()) tick(r.task) },
                    stuck = stuck, onSplit = { splitting = it }, onStuck = { stuck = !stuck },
                )
                if (top.isNotEmpty()) {
                    Text("THEN", fontSize = 11.sp, letterSpacing = 1.1.sp, color = Faint, fontWeight = FontWeight.SemiBold)
                    TopTasksCard(top.take(thenShow), ::tick) { state.tab = Tab.TASKS }
                }
                if (queue.slipped > 0) Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(WarnTint).border(1.dp, OverdueLine, RoundedCornerShape(14.dp))
                        .hand().clickable { state.tab = Tab.TASKS }.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(Warn))
                    Text("Late · ${queue.slipped} item${if (queue.slipped == 1) "" else "s"}", fontSize = 14.sp, color = Warn, modifier = Modifier.weight(1f).padding(start = 10.dp))
                    Text("Show ›", fontSize = 13.sp, color = Warn, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        val queueRight: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val todays = data.events.filter { it.on(today) }
                if (HomeCard.TODAY !in data.layout.hidden && todays.isNotEmpty()) DeckCard {
                    CardHead("Also today", "Calendar")
                    TodayRows(data.events, earlierOpen, onToggleEarlier = { earlierOpen = !earlierOpen; state.prefs.earlierOpenOn = if (earlierOpen) today.toString() else "" })
                }
                LeavePadRow(data.events, state.hangar?.tools.orEmpty().contains(uk.tomlowndes.capture.HangarTool.LAUNCH_PAD)) {
                    state.hangarTool = uk.tomlowndes.capture.HangarTool.LAUNCH_PAD; state.tab = Tab.HANGAR
                }
                if (data.recent.isNotEmpty()) DeckCard {
                    CardHead("Recent in vault", "Vault ›") { state.tab = Tab.VAULT }
                    data.recent.forEach { n ->
                        Line()
                        Row(Modifier.fillMaxWidth().hand().clickable { state.openInObsidian(n.path) }.padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(n.path.substringAfterLast('/').removeSuffix(".md"), fontSize = 13.5.sp, color = TextMain, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("›", color = Muted)
                        }
                    }
                }
            }
        }
        if (isNarrow()) Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            queueLeft(); queueRight()
        } else Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.weight(1.15f)) { queueLeft() }
            Box(Modifier.weight(1f)) { queueRight() }
        }
        if (dataLoaded && HomeCard.RAIL !in data.layout.hidden) Box(Modifier.padding(top = 14.dp)) { DeskRailCard(state, data.tasks) }
        val pickUp = { runCatching { keys.requestFocus() }; Unit }
        val restLeft = leftCards.filter { it != HomeCard.NEXT_STEP && it != HomeCard.TOP_TASKS && it != HomeCard.TODAY }
        val restRight = rightCards.filter { it != HomeCard.NEXT_STEP && it != HomeCard.TOP_TASKS && it != HomeCard.TODAY }
        val leftColumn: @Composable (Modifier) -> Unit = { m -> DeckDragColumn(m, restLeft, true, drag, pickUp, ::drop) { Show(it) } }
        val rightColumn: @Composable (Modifier) -> Unit = { m ->
            Column(m.onGloballyPositioned { drag.split = it.positionInRoot().x }) {
                DeckDragColumn(Modifier.fillMaxWidth(), restRight, false, drag, pickUp, ::drop) { Show(it) }
            }
        }
        if (restLeft.isNotEmpty() || restRight.isNotEmpty()) {
            if (isNarrow()) Column(Modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                leftColumn(Modifier.fillMaxWidth()); rightColumn(Modifier.fillMaxWidth())
            } else Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                leftColumn(Modifier.weight(1f)); rightColumn(Modifier.weight(1f))
            }
        }
    }
    drag.card?.let { c -> LiftedCard(drag, origin) { Show(c) } }
    }
}

/** Launch Pad on the Deck only in the same short window as the phone and Hangar: 30 minutes before leave-by, 15 after. */
@Composable
private fun LeavePadRow(events: List<uk.tomlowndes.capture.CalEvent>, inHangar: Boolean, onOpen: () -> Unit) {
    if (!inHangar) return
    val now = java.time.LocalDateTime.now()
    val next = events.filter { !it.allDay && it.end.isAfter(now) && it.start.toLocalDate() == now.toLocalDate() }.minByOrNull { it.start } ?: return
    val mins = java.time.Duration.between(now, next.start).toMinutes()
    if (mins !in -15..30) return
    val whenText = if (mins < 0) "${-mins} min late" else if (mins == 0L) "now" else "in ${mins} min"
    RowCard("↗ Launch Pad", "${next.title} · $whenText ›", onOpen)
}

/** The next few events. Named Calendar so it is not Next step or Later. */
@Composable
private fun CalendarRow(events: List<uk.tomlowndes.capture.CalEvent>, onOpen: () -> Unit) {
    val now = java.time.LocalDateTime.now()
    val next = uk.tomlowndes.capture.UpNext.events(events, now)
    if (next.isEmpty()) return
    val line = next.take(3).joinToString("  ·  ") { e ->
        val (a, b) = uk.tomlowndes.capture.UpNext.whenLines(e, now)
        "$a ${e.title}".let { if (b.isNotBlank() && b != "today") "$it" else it }
    }
    RowCard("Calendar", "$line ›", onOpen)
}

@Composable
private fun DeckCard(
    border: Color = Outline, bg: Color = Surface1, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(bg).border(1.dp, border, shape)
            .then(if (onClick != null) Modifier.hand().clickable(onClick = onClick) else Modifier),
        content = content
    )
}

@Composable
private fun CardHead(title: String, trailing: String? = null, onTrailing: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextMain)
        if (trailing != null) Text(
            trailing, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted,
            modifier = if (onTrailing != null) Modifier.hand().clickable(onClick = onTrailing) else Modifier
        )
    }
}

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(Outline))

@Composable
private fun MonoLabel(text: String, color: Color = Primary) =
    Text(text.uppercase(Locale.UK), fontSize = 12.sp, letterSpacing = 1.4.sp, fontFamily = FontFamily.Monospace, color = color)

@Composable
private fun TickBox(done: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier.size(17.dp).clip(shape).background(if (done) Purple else Color.Transparent)
            .border(1.5.dp, if (done) Purple else Muted, shape).hand().clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { if (done) Text("✓", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1A1530)) }
}

@Composable
private fun DuePill(d: LocalDate) {
    val overdue = d.isBefore(LocalDate.now())
    Text(
        d.format(DateTimeFormatter.ofPattern("EEE d", Locale.UK)), fontSize = 12.sp, fontFamily = FontFamily.Monospace,
        color = if (overdue) Warn else Muted,
        modifier = Modifier.clip(CircleShape).border(1.dp, if (overdue) OverdueLine else Outline, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp)
    )
}

@Composable
private fun DeckButton(text: String, primary: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text, textAlign = TextAlign.Center, fontSize = 13.5.sp,
        fontWeight = if (primary) FontWeight.Bold else FontWeight.Normal,
        color = if (primary) OnPrimary else Muted,
        modifier = modifier.clip(CircleShape)
            .then(if (primary) Modifier.background(Primary) else Modifier.border(1.dp, Outline, CircleShape))
            .hand().clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 9.dp)
    )
}

private fun clock(ms: Long): String {
    val s = (ms + 999) / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/** Next step, or the focus timer it started: Start counts down here, Finish writes the focus log and asks if it's done. */
@Composable
private fun NextStepCard(
    t: TaskItem?, run: FocusRun?,
    onStart: (TaskItem, Int) -> Unit, onLater: (TaskItem) -> Unit,
    onDone: (TaskItem) -> Unit = {},
    onPause: (FocusRun) -> Unit, onFinish: (FocusRun) -> Unit, onAnswer: (FocusRun, Boolean) -> Unit,
    stuck: Boolean = false, onSplit: (TaskItem) -> Unit = {}, onStuck: () -> Unit = {},
) {
    DeckCard(border = NextBorder, bg = NextBg) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            if (run != null) {
                MonoLabel(if (run.asking) "Focus · finished" else "Focus")
                Text(run.task.text, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = TextMain, modifier = Modifier.padding(top = 6.dp))
                if (run.asking) {
                    Text("Is it done?", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DeckButton("Done", primary = true) { onAnswer(run, true) }
                        DeckButton("Not yet", primary = false) { onAnswer(run, false) }
                    }
                } else {
                    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                    LaunchedEffect(run) { while (true) { now = System.currentTimeMillis(); delay(500) } }
                    val left = run.left(now)
                    Text(
                        clock(left) + if (run.pausedLeft != null) " · paused" else "",
                        fontSize = 28.sp, fontFamily = FontFamily.Monospace, color = if (left == 0L) TaskGreen else TextMain,
                        modifier = Modifier.padding(top = 6.dp, bottom = 12.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DeckButton("Finish", primary = true) { onFinish(run) }
                        if (left > 0) DeckButton(if (run.pausedLeft != null) "Resume" else "Pause", primary = false) { onPause(run) }
                    }
                }
                return@Column
            }
            MonoLabel(if (stuck) "Now · something short" else "Now")
            if (t == null) {
                Text("✓ All clear", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = TextMain, modifier = Modifier.padding(top = 6.dp))
                if (stuck) DeckButton("Any length", primary = false, modifier = Modifier.padding(top = 12.dp)) { onStuck() }
                return@Column
            }
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                PriorityFlag(Priority.of(t), Modifier.padding(end = 8.dp))
                Text(TaskViews.plainText(t), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = TextMain)
            }
            val mins = Deck.minutes(t)
            val meta = listOfNotNull(TaskViews.tags(t).firstOrNull()?.let { "#$it" }, t.due?.let { duePhrase(it) }, mins?.let { "about $it min" }).joinToString(" · ")
            Text(meta, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DeckButton("Start focus", primary = true) { onStart(t, mins ?: SHORT_MIN) }
                DeckButton("Done", primary = false) { onDone(t) }
                DeckButton("Later", primary = false) { onLater(t) }
            }
        }
    }
}

@Composable
private fun TopTasksCard(tasks: List<TaskItem>, onTick: (TaskItem) -> Unit, onAll: () -> Unit) {
    DeckCard {
        CardHead("Top tasks", "All tasks ›", onAll)
        tasks.forEach { t ->
            Line()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TickBox(false) { onTick(t) }
                Text(TaskViews.plainText(t), fontSize = 13.5.sp, color = TextMain, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                TaskViews.tags(t).firstOrNull()?.let { Text("#$it", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Purple) }
                Box(Modifier.weight(1f))
                t.due?.let { DuePill(it) }
            }
        }
    }
}

/** Habits: a bar and press button per counter, today's ticks with streaks. "Manage ›" opens Manage habits. */
@Composable
private fun HabitsCard(n: HabitsNote, onChange: ((HabitDay) -> HabitDay) -> Unit, onManage: () -> Unit) {
    val today = LocalDate.now()
    val day = n.day(today)
    val (done, total) = n.progress(today)
    DeckCard {
        CardHead("Habits", "$done of $total · Manage ›", onManage)
        n.on(today).forEach { h ->
            Line()
            if (h.counter) {
                val v = day.value(h)
                val over = h.max && v > h.goal
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(h.emoji.ifEmpty { h.name.take(1) }, fontSize = 13.sp)
                    Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(Surface2)) {
                        Box(Modifier.fillMaxWidth((v.toFloat() / h.goal.coerceAtLeast(1)).coerceIn(0f, 1f)).height(6.dp).background(if (over) Amber else Primary))
                    }
                    Text(Habits.short(h, v), fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = if (over) Amber else Muted)
                    Text(
                        Habits.press(h), color = Primary, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.clip(CircleShape).border(1.dp, Primary, CircleShape).hand()
                            .clickable { onChange { it.add(h, h.step) } }.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            } else {
                val on = h.name in day.done
                val streak = n.streak(h, today)
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TickBox(on) { onChange { it.toggle(h) } }
                    Text(h.label, fontSize = 13.5.sp, color = TextMain, modifier = Modifier.weight(1f))
                    if (streak > 0) Text("🔥 $streak", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted)
                }
            }
        }
    }
}

/** The detailed weather card. Clicking it shows or hides the Morning / Afternoon / Evening strip. */
@Composable
private fun WeatherCard(w: WeatherSummary, showStrip: Boolean, onToggle: () -> Unit) {
    DeckCard(border = WeatherBorder, bg = WeatherBg, onClick = onToggle) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MonoLabel(if (w.tomorrow) "Weather · Tomorrow" else "Weather", WeatherLabel)
                if (w.parts.isNotEmpty()) Text(if (showStrip) "▴" else "▾", fontSize = 12.sp, color = Muted)
            }
            Text("${w.high}° / ${w.low}° · ${w.headline}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextMain,
                modifier = Modifier.padding(top = 6.dp, bottom = 10.dp))
            if (showStrip && w.parts.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    w.parts.forEach { p ->
                        val shape = RoundedCornerShape(12.dp)
                        Column(
                            Modifier.weight(1f).clip(shape).background(WeatherSlot)
                                .border(1.dp, if (p.rain >= 50) WeatherSlotWet else WeatherSlotBorder, shape)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(p.name.uppercase(Locale.UK), fontSize = 12.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.2.sp, color = Muted)
                            Text(p.icon, fontSize = 18.sp, modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
                            Text("${p.temp}°", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextMain)
                            Text("${p.rain}%", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = WeatherLabel)
                        }
                    }
                }
            }
            Text(w.detail, fontSize = 13.5.sp, color = Muted, lineHeight = 20.sp)
            w.tip?.let { Text(it, fontSize = 13.5.sp, color = TextMain, lineHeight = 20.sp, modifier = Modifier.padding(top = 8.dp)) }
            w.tonight?.let {
                HorizontalDivider(color = WeatherBorder, modifier = Modifier.padding(top = 12.dp, bottom = 10.dp))
                Text(it, fontSize = 13.sp, color = Muted, lineHeight = 19.sp)
            }
        }
    }
}

@Composable
private fun ProjectCard(p: IdeaSummary, onOpen: () -> Unit) {
    DeckCard(onClick = onOpen) {
        CardHead("Projects", "Open ›")
        Line()
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(end = 18.dp)) {
            Box(Modifier.width(4.dp).fillMaxHeight().clip(RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp))
                .background(if (p.area == "work") WorkEdge else PersonalEdge))
            Column(Modifier.padding(start = 14.dp, top = 11.dp, bottom = 11.dp)) {
                Text(p.title, fontSize = 13.5.sp, color = TextMain)
                p.next?.let { Text("Next: $it", fontSize = 12.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)) }
            }
        }
    }
}

/**
 * Evening check-in (journal-prompt-v2): before 19:00, or once written, one row; from 19:00 the scales, ticks and
 * one-liners from `99 - Meta/Journal prompts.md` in two columns. Saves to this month's journal note (Ctrl+Enter).
 */
@Composable
private fun JournalCard(state: AppState, events: Int, written: Boolean, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    var open by remember { mutableStateOf(false) }
    val evening = LocalTime.now().hour >= Journal.ASK_FROM
    val month = today.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.UK)
    if (written && !open) {
        RowCard("📓 Journal", "✓ Written today · open $month ›") { state.openInObsidian(Journal.path(today)) }
        return
    }
    if (!evening && !open) {
        RowCard("📓 Journal", "write ›") { open = true }
        return
    }
    var prompts by remember { mutableStateOf<List<JournalPrompt>?>(null) }
    var answers by remember { mutableStateOf(emptyMap<String, String>()) }
    var note by remember { mutableStateOf("") }
    var noteOpen by remember { mutableStateOf(false) }
    var facts by remember { mutableStateOf(JournalFacts(events = events)) }
    val dictation = remember { DesktopDictation() }
    DisposableEffect(Unit) { onDispose { dictation.stop() } }
    fun toggleMic() {
        if (dictation.listening) {
            val t = Journal.tidySpoken(dictation.stop())
            if (t.isNotEmpty()) { note = listOf(note.trim(), t).filter { it.isNotEmpty() }.joinToString("\n"); noteOpen = true }
        } else if (!dictation.start()) state.say("Couldn't start Windows dictation")
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(state.vault) {
        val v = state.vault ?: return@LaunchedEffect
        state.io { Triple(Journal.loadPrompts(v), Journal.start(v, today, Journal.loadPrompts(v)), Journal.facts(v, today, events)) }?.let { (p, e, f) ->
            prompts = p; answers = e.answers; note = e.note; noteOpen = e.note.isNotBlank(); facts = f
        }
    }
    fun save() {
        val v = state.vault ?: return
        val list = prompts ?: return
        scope.launch {
            state.io("Couldn't write the journal") { Journal.saveWithMood(v, today, list, JournalEntry(answers, note), facts) } ?: return@launch
            state.say("Saved to ${Journal.path(today).substringAfterLast('/')}")
            open = false
            onSaved()
        }
    }
    val list = prompts
    val asked = list?.filter { it.kind != JournalKind.LINE }.orEmpty()
    DeckCard {
        // 1–9 and 0 tick (or step through) the rows in order, unless you're typing in a box.
        val keyed = (asked.filter { it.kind != JournalKind.TICK } + asked.filter { it.kind == JournalKind.TICK }).take(10)
        val digits = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine, Key.Zero)
        Column(Modifier.focusRequester(focus).focusable().onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.Enter && e.isCtrlPressed) { save(); true } else false
        }.onKeyEvent { e ->
            val i = digits.indexOf(e.key)
            if (e.type != KeyEventType.KeyDown || i < 0 || e.isCtrlPressed || e.isAltPressed) return@onKeyEvent false
            val p = keyed.getOrNull(i) ?: return@onKeyEvent false
            val a = answers[p.key]
            answers = when (p.kind) {
                JournalKind.TICK -> if (a == "y") answers - p.key else answers + (p.key to "y")
                else -> {
                    val values = if (p.kind == JournalKind.MOOD) p.options.indices.map { (it + 1).toString() } else p.options
                    val next = values.indexOf(a) + 1
                    if (next >= values.size) answers - p.key else answers + (p.key to values[next])
                }
            }
            true
        }) {
            CardHead("📓 Evening check-in", if (asked.isEmpty()) null else "${JournalEntry(answers).answered(asked)} of ${asked.size}")
            if (list == null) {
                Text("Loading…", fontSize = 13.sp, color = Muted, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
                return@Column
            }
            @Composable
            fun Item(p: JournalPrompt, mod: Modifier) {
                val a = answers[p.key]
                Row(mod.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val n = keyed.indexOf(p)
                    if (n >= 0) Text(if (n == 9) "0" else "${n + 1}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Faint)
                    Text("${p.emoji} ${p.short}", fontSize = 13.sp, color = TextMain, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (p.kind == JournalKind.TICK) {
                        val on = a == "y"
                        val shape = RoundedCornerShape(5.dp)
                        Box(
                            Modifier.size(18.dp).clip(shape).background(if (on) TaskGreen else Color.Transparent)
                                .border(1.5.dp, if (on) TaskGreen else Muted, shape).hand()
                                .clickable { answers = if (on) answers - p.key else answers + (p.key to "y") },
                            contentAlignment = Alignment.Center
                        ) { if (on) Text("✓", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0B1F17)) }
                    } else p.options.forEachIndexed { n, o ->
                        val value = if (p.kind == JournalKind.MOOD) (n + 1).toString() else o
                        val on = a == value
                        Text(
                            o, fontSize = 12.sp, color = if (on) Primary else Muted,
                            modifier = Modifier.clip(CircleShape).background(if (on) PrimaryTint else Color.Transparent)
                                .border(1.dp, if (on) Primary else Outline, CircleShape).hand()
                                .clickable { answers = if (on) answers - p.key else answers + (p.key to value) }
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            // Scales down the left, ticks down the right, like the mockup.
            val scales = asked.filter { it.kind != JournalKind.TICK }
            val ticks = asked.filter { it.kind == JournalKind.TICK }
            val half = (scales.size + ticks.size + 1) / 2
            val colA = (scales + ticks).take(half)
            val colB = (scales + ticks).drop(half)
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                Column(Modifier.weight(1f)) { colA.forEach { Item(it, Modifier.fillMaxWidth()) } }
                Column(Modifier.weight(1f)) { colB.forEach { Item(it, Modifier.fillMaxWidth()) } }
            }
            list.filter { it.kind == JournalKind.LINE }.forEach { p ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${p.emoji} ${p.short}", fontSize = 13.sp, color = TextMain, modifier = Modifier.width(150.dp))
                    Field(answers[p.key].orEmpty(), { answers = answers + (p.key to it.replace("\n", " ")) }, Modifier.weight(1f), placeholder = "optional", fontSize = 13)
                }
            }
            if (dictation.listening) Text(dictation.heard.ifBlank { "Listening… (Windows dictation)" }, fontSize = 12.sp, color = Muted,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp))
            if (noteOpen) Field(note, { note = it }, Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
                placeholder = "Anything else about today", singleLine = false, minLines = 3, fontSize = 13)
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                facts.parts().takeIf { it.isNotEmpty() }?.let {
                    Text(it.joinToString(" · "), fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted,
                        modifier = Modifier.clip(CircleShape).background(Surface2).padding(horizontal = 9.dp, vertical = 3.dp))
                }
                DeckButton(if (dictation.listening) "■ Stop" else "🎤", primary = false) { toggleMic() }
                if (!noteOpen) DeckButton("+ Note", primary = false) { noteOpen = true }
                Box(Modifier.weight(1f))
                DeckButton("Save · Ctrl+Enter", primary = true) { save() }
            }
        }
    }
}

@Composable
private fun RowCard(title: String, trailing: String, onClick: () -> Unit) {
    DeckCard(onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, fontSize = 14.sp, color = TextMain)
            Text(trailing, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted)
        }
    }
}


/** Home chores that need doing (home-life-v1): the fullest few, click the box to mark done today. */
@Composable
private fun ChoresCard(due: List<uk.tomlowndes.capture.Chore>, today: LocalDate, total: Int, onDone: (uk.tomlowndes.capture.Chore) -> Unit, onOpen: () -> Unit) {
    DeckCard {
        CardHead("🏠 Home", "$total need doing ›", onOpen)
        Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            due.forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(18.dp).clip(RoundedCornerShape(5.dp)).border(2.dp, Primary, RoundedCornerShape(5.dp)).hand().clickable { onDone(c) })
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.label, fontSize = 13.5.sp, color = TextMain, modifier = Modifier.weight(1f))
                            Text(c.ageLabel(today), fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = choreColour(c.fill(today)))
                        }
                        ChoreBar(c.fill(today), Modifier.padding(top = 5.dp))
                    }
                }
            }
        }
    }
}

/** From your reading (home-life-v1): one passage from an article you've read, with Open, Keep and Next. */
@Composable
private fun ReadingCard(p: uk.tomlowndes.capture.Passage, onOpen: () -> Unit, onKeep: () -> Unit, onNext: () -> Unit) {
    DeckCard {
        CardHead("From your reading")
        Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp)) {
            Text("“${uk.tomlowndes.capture.Highlights.short(p.text, 280)}”", fontSize = 14.sp, lineHeight = 21.sp, color = TextMain, fontStyle = FontStyle.Italic)
            Text("— ${p.title}", fontSize = 12.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextAction("Open", onClick = onOpen)
                TextAction("♡ Keep", onClick = onKeep)
                TextAction("Next", Muted, onClick = onNext)
            }
        }
    }
}
