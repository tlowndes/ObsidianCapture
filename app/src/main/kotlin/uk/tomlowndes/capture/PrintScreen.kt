package uk.tomlowndes.capture

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private const val SLIP_OWNER = "Tom"

/** The Daily Slip choices, kept on the phone. */
private object SlipPrefs {
    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences("slip", Context.MODE_PRIVATE)
    fun load(ctx: Context) = p(ctx).let {
        SlipOptions(
            it.getBoolean("weather", true), it.getBoolean("calendar", true), it.getBoolean("month", true),
            it.getBoolean("todo", true), it.getBoolean("tomorrow", true), it.getBoolean("blank", true), it.getBoolean("sudoku", true),
            it.getBoolean("tomorrowEvents", true), it.getBoolean("brief", true), it.getBoolean("dontForget", true),
            quote = it.getBoolean("quote", true),
        )
    }
    fun save(ctx: Context, o: SlipOptions) = p(ctx).edit()
        .putBoolean("weather", o.weather).putBoolean("calendar", o.calendar).putBoolean("month", o.month)
        .putBoolean("todo", o.todo).putBoolean("tomorrow", o.tomorrow).putBoolean("blank", o.blank).putBoolean("sudoku", o.sudoku)
        .putBoolean("tomorrowEvents", o.tomorrowEvents).putBoolean("brief", o.brief).putBoolean("dontForget", o.dontForget)
        .putBoolean("quote", o.quote)
        .apply()
}

/** The Week slip choices (slip-week-v2), kept on the phone. */
private object WeekPrefs {
    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences("slip_week", Context.MODE_PRIVATE)
    fun load(ctx: Context) = p(ctx).let {
        WeekOptions(it.getBoolean("events", true), it.getBoolean("todo", true), it.getBoolean("bills", true),
            it.getBoolean("writeLine", true), it.getBoolean("skipPast", true))
    }
    fun save(ctx: Context, o: WeekOptions) = p(ctx).edit()
        .putBoolean("events", o.events).putBoolean("todo", o.todo).putBoolean("bills", o.bills)
        .putBoolean("writeLine", o.writeLine).putBoolean("skipPast", o.skipPast).apply()
}

/** Text size for every slip (printables-v1): Normal or Large, kept on the phone and handed to [SlipRender.large]. */
internal object SlipText {
    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences("slip", Context.MODE_PRIVATE)
    fun load(ctx: Context): Boolean = p(ctx).getBoolean("large", false).also { SlipRender.large = it }
    fun save(ctx: Context, large: Boolean) { p(ctx).edit().putBoolean("large", large).apply(); SlipRender.large = large }
}

/** Which printout the screen is making: the Daily Slip, the Week slip, the Bills slip or a list (printables-v1). */
private enum class SlipMode(val label: String) { DAILY("Daily"), WEEK("Week"), BILLS("Bills"), LIST("List"), TICKETS("Tickets") }

/** Which open tasks the Tickets mode offers (four-fixes-v1). */
private enum class TicketRange(val label: String) {
    TODAY("Today"), TOMORROW("Tomorrow"), WEEK("This week"), OVERDUE("Overdue"), ALL("All open");

    fun has(due: LocalDate?, today: LocalDate): Boolean = when (this) {
        TODAY -> due == today
        TOMORROW -> due == today.plusDays(1)
        WEEK -> due != null && !due.isBefore(today) && !due.isAfter(today.plusDays(6))
        OVERDUE -> due != null && due.isBefore(today)
        ALL -> true
    }
}

private fun taskKey(t: TaskItem) = "${t.path}|${t.raw}"

/** What the slip is built from: loaded once when the screen opens. */
private data class SlipSources(
    val tasks: List<TaskItem>, val events: List<CalEvent>, val weather: WeatherSummary?, val jobs: List<Job> = emptyList(),
    val done: List<TickedTask> = emptyList(), val lists: List<String> = emptyList(),
    val quote: Pair<String, String>? = null,
)

/**
 * Daily Slip: pick what goes on today's printout, see it, and print it on the pocket thermal printer
 * (Phomemo M02 Pro, over Bluetooth). Reads the same tasks, Proton calendars and forecast as the Deck.
 */
@Composable
fun PrintScreen(vault: Uri?, snack: SnackbarHostState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var fullPreview by remember { mutableStateOf(false) }
    var opts by remember { mutableStateOf(SlipPrefs.load(ctx)) }
    var sources by remember { mutableStateOf<SlipSources?>(null) }
    var slip by remember { mutableStateOf<Bitmap?>(null) }
    // The day the slip is for (slip-any-day-v1). Opens on today every time.
    val today = remember { LocalDate.now() }
    var day by remember { mutableStateOf(today) }
    var pickingDay by remember { mutableStateOf(false) }
    // Daily | Week (slip-week-v2). The Week slip is its own printout.
    var mode by remember { mutableStateOf(SlipMode.DAILY) }
    val weekMode = mode == SlipMode.WEEK
    var large by remember { mutableStateOf(SlipText.load(ctx)) }
    // Bills slip: this month or next, paid ones shown or not.
    var billsNext by remember { mutableStateOf(false) }
    var showPaid by remember { mutableStateOf(true) }
    var billsImg by remember { mutableStateOf<Bitmap?>(null) }
    // List slip: a list note from the vault, or one typed here.
    var listPath by remember { mutableStateOf<String?>(null) }
    var typed by remember { mutableStateOf("") }
    var byHeading by remember { mutableStateOf(true) }
    var skipTicked by remember { mutableStateOf(true) }
    var listImg by remember { mutableStateOf<Bitmap?>(null) }
    // Tickets: a range of open tasks, each ticked to print (four-fixes-v1).
    var range by remember { mutableStateOf(TicketRange.TODAY) }
    var picked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var ticketsImg by remember { mutableStateOf<Bitmap?>(null) }
    var reload by remember { mutableStateOf(0) }
    var nextWeek by remember { mutableStateOf(WeekSlip.startsOnNext(today)) }
    var wopts by remember { mutableStateOf(WeekPrefs.load(ctx)) }
    var weekImg by remember { mutableStateOf<Bitmap?>(null) }
    /** The forecast for [day]: today's comes with [sources]; later days are looked up when picked. */
    var dayWeather by remember { mutableStateOf<WeatherSummary?>(null) }
    var dayWeatherFor by remember { mutableStateOf<LocalDate?>(null) }
    var printer by remember { mutableStateOf(SlipPrinter.saved(ctx)) }
    val prefs = remember { AppPrefs(ctx) }
    val secrets = remember { SecretStore(ctx) }
    val who = prefs.assistantName
    val jarvisAddress = prefs.jarvisAddress
    val jarvisToken = secrets.jarvisToken.orEmpty()
    val jarvisDemo = Jarvis.isDemo(jarvisAddress)
    val api = prefs.phoneBrain && !secrets.claudeKey.isNullOrBlank() && !jarvisDemo
    val jarvisReady = jarvisDemo || api || (jarvisAddress.isNotBlank() && jarvisToken.isNotBlank())
    /** Jarvis's In brief lines; null until asked, or when it couldn't be reached. */
    var brief by remember { mutableStateOf<String?>(null) }
    var briefFor by remember { mutableStateOf<LocalDate?>(null) }
    var briefNote by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(SlipPrinter.allowed(ctx)) }
    var afterAllow by remember { mutableStateOf<(() -> Unit)?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        allowed = r.values.all { it }
        if (allowed) afterAllow?.invoke() else status = "Flight Deck needs Bluetooth permission to reach the printer."
        afterAllow = null
    }
    fun withBluetooth(then: () -> Unit) {
        if (allowed) then() else { afterAllow = then; ask.launch(SlipPrinter.permissions) }
    }

    LaunchedEffect(vault, reload) {
        sources = withContext(Dispatchers.IO) {
            val lists = vault?.let { runCatching { VaultWriter(ctx, it).listTaskLists() }.getOrNull() }
            // Bills switched off in Where things live: the slips leave them out too (printed-marks-v1).
            val places = vault?.let { runCatching { PhonePlaces.load(ctx, it, AppPrefs(ctx)) }.getOrNull() }
            val tasks = Places.forBills(lists?.open.orEmpty(), places)
            val on = vault?.let { runCatching { CalendarConfig.load(appVault(ctx, it)) }.getOrNull() }?.filter { it.enabled }?.map { it.id }?.toSet()
            val events = CalendarSync.cached(ctx).filter { on == null || it.id in on || it.id == AppEvents.CAL_ID }.flatMap { it.events }
            val weather = runCatching { WeatherFetch.today(ctx) }.getOrNull()
            val jobs = vault?.let { runCatching { Jobs.list(appVault(ctx, it)) }.getOrNull() }.orEmpty()
            val listNotes = vault?.let { v ->
                runCatching { NoteIndex.paths(appVault(ctx, v)).filter { PrintDocs.looksLikeList(it.path) }.sortedByDescending { it.modified }.take(6).map { it.path } }.getOrNull()
            }.orEmpty()
            val quote = vault?.let { runCatching { Highlights.slipQuote(appVault(ctx, it), today) }.getOrNull() }
            SlipSources(tasks, events, weather, jobs, lists?.done.orEmpty(), listNotes, quote)
        }
    }
    LaunchedEffect(sources, day) {
        val src = sources ?: return@LaunchedEffect
        dayWeather = if (day == today) src.weather else withContext(Dispatchers.IO) { runCatching { WeatherFetch.forDay(ctx, day) }.getOrNull() }
        dayWeatherFor = day
    }
    // In brief: asked once per day picked, only while the switch is on.
    LaunchedEffect(sources, opts.brief, day, dayWeatherFor) {
        val src = sources ?: return@LaunchedEffect
        if (dayWeatherFor != day) return@LaunchedEffect
        if (!opts.brief || (brief != null && briefFor == day)) return@LaunchedEffect
        if (!jarvisReady) { briefNote = "Set up $who in Settings to use this"; return@LaunchedEffect }
        brief = null
        briefNote = "Asking $who…"
        val forDay = day
        val r = withContext(Dispatchers.IO) {
            runCatching {
                val prompt = Summary.dayPrompt(Slip.build(forDay, src.tasks, src.events, dayWeather, SlipOptions(), today))
                val reply = when {
                    jarvisDemo -> null
                    api -> PhoneBrain.complete(secrets.claudeKey!!, prompt, "You are $who. UK English. Follow the request exactly.").also {
                        prefs.spend("Printing", PhoneBrain.costUsd(PhoneBrain.FAST, it.inTok, it.outTok))
                    }.reply
                    else -> Jarvis.sendText(jarvisAddress, jarvisToken, prompt, "jarvis").reply
                }
                if (jarvisDemo) Summary.demoBrief(forDay) else Summary.brief(reply.orEmpty())
            }
        }
        if (forDay != day) return@LaunchedEffect
        brief = r.getOrNull(); briefFor = forDay
        briefNote = if (brief != null) null else "Couldn't reach $who, so the slip prints without it"
    }
    LaunchedEffect(sources, opts, brief, day, dayWeatherFor, large) {
        val src = sources ?: return@LaunchedEffect
        if (dayWeatherFor != day) return@LaunchedEffect
        slip = withContext(Dispatchers.Default) {
            runCatching {
                val content = Slip.build(day, src.tasks, src.events, dayWeather, opts, today, src.jobs)
                    .copy(brief = brief?.takeIf { opts.brief && briefFor == day }, quote = src.quote?.takeIf { opts.quote })
                SlipRender.draw(content, SLIP_OWNER)
            }.getOrNull()
        }
    }
    LaunchedEffect(sources, wopts, nextWeek, large) {
        val src = sources ?: return@LaunchedEffect
        weekImg = withContext(Dispatchers.Default) {
            runCatching { SlipRender.drawWeek(WeekSlip.build(today, nextWeek, src.tasks, src.events, wopts)) }.getOrNull()
        }
    }
    fun set(o: SlipOptions) { opts = o; SlipPrefs.save(ctx, o) }
    fun setWeek(o: WeekOptions) { wopts = o; WeekPrefs.save(ctx, o) }
    LaunchedEffect(sources, billsNext, showPaid, large) {
        val src = sources ?: return@LaunchedEffect
        val month = today.withDayOfMonth(1).plusMonths(if (billsNext) 1 else 0)
        billsImg = withContext(Dispatchers.Default) { runCatching { SlipRender.drawBills(PrintDocs.bills(src.tasks, src.done, month, showPaid, today)) }.getOrNull() }
    }
    LaunchedEffect(sources, listPath, typed, byHeading, skipTicked, large) {
        val src = sources ?: return@LaunchedEffect
        if (listPath == null && typed.isBlank()) { listImg = null; return@LaunchedEffect }
        val path = listPath
        val doc = if (path != null) withContext(Dispatchers.IO) {
            runCatching { PrintDocs.listFrom(VaultTasks.noteName(path), VaultIo.read(appVault(ctx, vault!!), path), byHeading, skipTicked, today) }.getOrNull()
        } else PrintDocs.typed(typed, today)
        listImg = doc?.let { d -> withContext(Dispatchers.Default) { runCatching { SlipRender.drawList(d) }.getOrNull() } }
    }
    // Tickets: top-level open tasks in the range that aren't already hanging on the rail.
    val candidates = remember(sources, range) {
        val open = sources?.tasks.orEmpty()
        Subtasks.nest(open, open).top.filter { TicketRail.railId(it.raw) == null && range.has(it.due, today) }
            .sortedWith(compareBy({ it.due ?: LocalDate.MAX }, { it.text }))
    }
    LaunchedEffect(candidates) { picked = candidates.map { taskKey(it) }.toSet() }
    var ticketSteps by remember { mutableStateOf(prefs.ticketSteps) }
    LaunchedEffect(sources, picked, candidates, ticketSteps, large) {
        val src = sources ?: return@LaunchedEffect
        val chosen = candidates.filter { taskKey(it) in picked }
        if (chosen.isEmpty()) { ticketsImg = null; return@LaunchedEffect }
        ticketsImg = withContext(Dispatchers.Default) {
            runCatching {
                val taken = TicketRail.taken(src.tasks, src.done).toMutableSet()
                val now = java.time.LocalTime.now()
                TicketRender.draw(chosen.map { t ->
                    val id = TicketRail.nextId(TicketRail.prefix(t.text), taken).also { taken += it }
                    TicketRail.ticket(t, id, today, now, if (ticketSteps) TicketRail.stepsOf(t, src.tasks) else emptyList())
                })
            }.getOrNull()
        }
    }
    val shown = when (mode) { SlipMode.DAILY -> slip; SlipMode.WEEK -> weekImg; SlipMode.BILLS -> billsImg; SlipMode.LIST -> listImg; SlipMode.TICKETS -> ticketsImg }

    fun printSlip() {
        val pr = printer ?: run { picking = true; return }
        val bmp = shown ?: return
        if (!SlipPrinter.bluetoothOn(ctx)) { status = "Bluetooth is off. Switch it on and try again."; return }
        busy = true; status = "Connecting to ${pr.name}…"
        scope.launch {
            // Ticket Rail (ticket-rail-v1): today's Daily Slip brings the morning's task tickets with it.
            val app = AppPrefs(ctx)
            val withTickets = mode == SlipMode.DAILY && day == today && vault != null && app.ticketsWithSlip &&
                Hangar.parse(app.hangarTools)?.contains(HangarTool.TICKET_RAIL) == true
            var tickets = 0
            val r = runCatching {
                if (mode == SlipMode.TICKETS) {
                    val chosen = candidates.filter { taskKey(it) in picked }
                    val before = if (app.ticketsWithSlip) slip else null
                    tickets = TicketPrint.print(ctx, vault!!, chosen, before = before) { status = it }
                    reload++
                    return@runCatching
                }
                val run = if (withTickets) runCatching { TicketPrint.morning(ctx, vault!!, today) }.getOrDefault(emptyList()) else emptyList()
                if (run.isNotEmpty()) tickets = TicketPrint.print(ctx, vault!!, run, before = bmp) { status = it }
                else {
                    val job = withContext(Dispatchers.Default) { SlipRender.job(bmp) }
                    withContext(Dispatchers.IO) { SlipPrinter.print(ctx, pr, job) { pc -> status = "Printing on ${pr.name} · $pc%" } }
                }
            }
            busy = false
            status = r.fold({ if (mode == SlipMode.TICKETS) "$tickets ticket${if (tickets == 1) "" else "s"} printed." else if (tickets > 0) "Printed on ${pr.name}, with $tickets ticket${if (tickets == 1) "" else "s"} for the rail." else "Printed on ${pr.name}." }, { it.message ?: "Printing failed" })
            if (r.isSuccess && tickets > 0) TicketMarks.warning?.let { status = it }
            if (r.isFailure || (tickets > 0 && TicketMarks.warning != null)) snack.showSnackbar(status!!)
        }
    }

    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 18.dp)) {
        Text("‹ Deck", color = Muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(onClick = onBack).padding(top = 10.dp))
        Text(when (mode) { SlipMode.DAILY -> "Daily Slip"; SlipMode.WEEK -> "Week slip"; SlipMode.BILLS -> "Bills slip"; SlipMode.LIST -> "Print a list"; SlipMode.TICKETS -> "Print tickets" }, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
        val dayName = day.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.UK)
        Text(when {
            mode == SlipMode.WEEK -> "The week ahead, one day under another."
            mode == SlipMode.BILLS -> "The month's bills: left to pay, and paid."
            mode == SlipMode.LIST -> "From a vault note, or type one now."
            mode == SlipMode.TICKETS -> "Task tickets for the rail: pick a range, tick what to print."
            day == today -> "Today's weather, calendar and to-dos on your pocket printer."
            else -> "$dayName's weather, calendar and to-dos."
        }, fontSize = 13.sp, color = Muted, modifier = Modifier.padding(bottom = 10.dp))
        ModeSwitch(SlipMode.values().map { it.label }, mode.ordinal) { mode = SlipMode.values()[it] }
        Spacer(Modifier.height(4.dp))

        if (mode == SlipMode.DAILY) {
            GroupLabel("Day")
            DayStrip(day, today, onPick = { day = it }, onMore = { pickingDay = true })
        }
        GroupLabel("Preview")
        Box(
            Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(max = PREVIEW_MAX).clip(RoundedCornerShape(6.dp)).background(Color.White)
                .border(1.dp, Outline, RoundedCornerShape(6.dp)).clickable(enabled = shown != null) { fullPreview = true }.padding(vertical = 10.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            val b = shown
            if (b == null) Text(when (mode) {
                SlipMode.WEEK -> "Getting the week's details…"
                SlipMode.LIST -> if (sources == null) "Reading the vault…" else "Pick a list or type one."
                SlipMode.BILLS -> "Getting your bills…"
                SlipMode.DAILY -> "Getting the day's details…"
                SlipMode.TICKETS -> "Tick some tasks to see their tickets."
            }, color = Color.DarkGray, fontSize = 13.sp, modifier = Modifier.padding(24.dp))
            else {
                Image(b.asImageBitmap(), "Preview of the slip", Modifier.fillMaxWidth(0.86f).wrapContentHeight(Alignment.Top, unbounded = true),
                    contentScale = ContentScale.FillWidth, alignment = Alignment.TopCenter, filterQuality = FilterQuality.Medium)
                // A long slip fades out at the bottom; tap for the whole thing (print-top-v1).
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(44.dp)
                    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0f), Color.White))))
                Text("Tap to see the whole slip", color = Color(0xFF3C62C8), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp))
            }
        }
        Button(
            onClick = { withBluetooth { printSlip() } }, enabled = !busy && shown != null,
            colors = ButtonDefaults.buttonColors(containerColor = Primary, contentColor = OnPrimary),
            shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(52.dp)
        ) {
            if (busy) CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), color = OnPrimary, strokeWidth = 2.dp)
            else Text(when {
                printer == null -> "Choose a printer"
                weekMode -> if (nextWeek) "Print next week" else "Print this week"
                mode == SlipMode.BILLS -> "Print " + today.withDayOfMonth(1).plusMonths(if (billsNext) 1 else 0).format(java.time.format.DateTimeFormatter.ofPattern("MMMM", java.util.Locale.UK)) + "'s bills"
                mode == SlipMode.LIST -> "Print list"
                mode == SlipMode.TICKETS -> "Print ${picked.size} ticket${if (picked.size == 1) "" else "s"}" + (ticketsImg?.let { " · " + TicketRail.paperLabel(it.height) } ?: "")
                else -> Slip.printLabel(day, today)
            }, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
        status?.let { Text(it, fontSize = 13.sp, color = Muted, modifier = Modifier.padding(top = 8.dp)) }

        // One printer line under the button (print-top-v1): name, text size, Change.
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("🖨 " + (printer?.name ?: "No printer yet"), fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f))
            AppChip(!large, { large = false; SlipText.save(ctx, false) }, { Text("Normal") })
            AppChip(large, { large = true; SlipText.save(ctx, true) }, { Text("Large") })
            TextButton(onClick = { withBluetooth { picking = true } }) { Text(if (printer == null) "Choose" else "Change", color = Primary) }
        }
        Spacer(Modifier.height(10.dp))
        if (mode == SlipMode.TICKETS) {
            GroupLabel("Which tasks")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TicketRange.values().forEach { r -> AppChip(range == r, { range = r }, { Text(r.label) }) }
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${candidates.size} task${if (candidates.size == 1) "" else "s"} · not already on the rail", fontSize = 12.sp, color = Muted, modifier = Modifier.weight(1f))
                val all = candidates.isNotEmpty() && picked.size == candidates.size
                TextButton(onClick = { picked = if (all) emptySet() else candidates.map { taskKey(it) }.toSet() }) { Text(if (all) "Untick all" else "Tick all", color = Primary) }
            }
            if (candidates.isEmpty()) Text(if (sources == null) "Reading the vault…" else "Nothing open in that range.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
            candidates.forEach { t ->
                val k = taskKey(t)
                Row(Modifier.fillMaxWidth().clickable { picked = if (k in picked) picked - k else picked + k }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TickBox(k in picked, { picked = if (k in picked) picked - k else picked + k }, size = 22.dp)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(Tags.strip(t.text), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(t.due?.let { TicketRail.slot(it, today).first } ?: "No date", fontSize = 12.sp, color = Muted)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            SettingRow("Print steps on the ticket", "Sub-tasks as tick boxes") { AppSwitch(ticketSteps) { ticketSteps = it; prefs.ticketSteps = it } }
            var withSlip by remember { mutableStateOf(prefs.ticketsWithSlip) }
            SettingRow("Also print with the Daily Slip", "Slip first, tickets after it") { AppSwitch(withSlip) { withSlip = it; prefs.ticketsWithSlip = it } }
        } else if (mode == SlipMode.BILLS) {
            GroupLabel("Month")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val m = today.withDayOfMonth(1)
                DayTile("This month", m.format(java.time.format.DateTimeFormatter.ofPattern("MMMM", java.util.Locale.UK)), !billsNext) { billsNext = false }
                DayTile("Next month", m.plusMonths(1).format(java.time.format.DateTimeFormatter.ofPattern("MMMM", java.util.Locale.UK)), billsNext) { billsNext = true }
            }
            Spacer(Modifier.height(4.dp))
            SettingRow("Show paid bills", "Ticked, with a strike") { AppSwitch(showPaid) { showPaid = it } }
        } else if (mode == SlipMode.LIST) {
            GroupLabel("From")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                sources?.lists.orEmpty().forEach { path ->
                    AppChip(listPath == path, { listPath = path }, { Text(VaultTasks.noteName(path)) })
                }
                AppChip(listPath == null, { listPath = null }, { Text("📝 Type a list") })
            }
            if (sources != null && sources?.lists.isNullOrEmpty()) Text("No list notes found. Notes with shopping, packing or list in the name show here, or print one from the Vault reader's 🧾.",
                fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
            if (listPath == null) OutlinedTextField(
                value = typed, onValueChange = { typed = it }, minLines = 4,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(14.dp), colors = fieldColors(),
                placeholder = { Text("One item per line") },
            ) else {
                Spacer(Modifier.height(6.dp))
                SettingRow("Group by heading", "Uses the note's ## headings") { AppSwitch(byHeading) { byHeading = it } }
                SettingRow("Leave out ticked items") { AppSwitch(skipTicked) { skipTicked = it } }
            }
        } else if (weekMode) {
            GroupLabel("Week")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val mon = WeekSlip.monday(today)
                DayTile("This week", WeekSlip.pickLabel(mon), !nextWeek) { nextWeek = false }
                DayTile("Next week", WeekSlip.pickLabel(mon.plusDays(7)), nextWeek) { nextWeek = true }
            }
            Spacer(Modifier.height(4.dp))
            GroupLabel("Each day shows")
            SettingRow("Events", "Times and titles from your Proton calendars") { AppSwitch(wopts.events) { setWeek(wopts.copy(events = it)) } }
            SettingRow("To-dos", "Due that day, as tick boxes") { AppSwitch(wopts.todo) { setWeek(wopts.copy(todo = it)) } }
            SettingRow("Bills", "With the amount") { AppSwitch(wopts.bills) { setWeek(wopts.copy(bills = it)) } }
            SettingRow("Write-in line", "A blank line under each day") { AppSwitch(wopts.writeLine) { setWeek(wopts.copy(writeLine = it)) } }
            SettingRow("Past days", "Leave out days already gone") { AppSwitch(wopts.skipPast) { setWeek(wopts.copy(skipPast = it)) } }
        } else {

            GroupLabel("On the slip")
            SettingRow("In brief", briefNote ?: if (day == today) "$who sums up the day in 3 lines" else "$who sums up $dayName in 3 lines") { AppSwitch(opts.brief) { set(opts.copy(brief = it)) } }
            SettingRow("Weather", when {
                day != today && dayWeatherFor == day && dayWeather == null ->
                    if (day.isAfter(today.plusDays(Weather.DAYS - 1L))) "No forecast that far out" else "No forecast for $dayName yet"
                day != today -> dayWeather?.let { "Forecast for ${dayName.take(3)}: ${it.high}°, ${it.headline.replaceFirstChar { c -> c.lowercase() }}" } ?: "Getting the forecast…"
                else -> sources?.weather?.let { if (it.tomorrow) "Tomorrow's forecast (it's after sunset)" else it.headline }
                    ?: "No forecast yet: allow location on the Deck"
            }) { AppSwitch(opts.weather) { set(opts.copy(weather = it)) } }
            SettingRow("Calendar", "Your Proton events") { AppSwitch(opts.calendar) { set(opts.copy(calendar = it)) } }
            if (opts.calendar) {
                SettingRow("Tomorrow's events") { AppSwitch(opts.tomorrowEvents) { set(opts.copy(tomorrowEvents = it)) } }
                SettingRow("Month grid", "This month with today marked") { AppSwitch(opts.month) { set(opts.copy(month = it)) } }
            }
            SettingRow("Don't forget", "Bills due soon and job follow-ups") { AppSwitch(opts.dontForget) { set(opts.copy(dontForget = it)) } }
            SettingRow("From your reading", if (sources?.quote == null) "Nothing read yet to quote" else "One passage from an article you've read") { AppSwitch(opts.quote) { set(opts.copy(quote = it)) } }
            SettingRow("To-dos", if (day == today) "Overdue and due today" else "Due $dayName, plus anything still late") { AppSwitch(opts.todo) { set(opts.copy(todo = it)) } }
            if (opts.todo) {
                SettingRow("Tomorrow's to-dos") { AppSwitch(opts.tomorrow) { set(opts.copy(tomorrow = it)) } }
                SettingRow("Blank lines", "Three empty boxes to write in") { AppSwitch(opts.blank) { set(opts.copy(blank = it)) } }
            }
            SettingRow("Sudoku", if (day == today) "A new puzzle each day" else "$dayName's puzzle") { AppSwitch(opts.sudoku) { set(opts.copy(sudoku = it)) } }
        }

        // Back up to the preview after flipping switches (print-top-v1).
        OutlinedButton(
            onClick = { scope.launch { scroll.animateScrollTo(0) } }, shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, Primary), modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 28.dp).height(48.dp)
        ) { Text("↑ Back to preview", color = Primary, fontWeight = FontWeight.SemiBold) }
    }

    if (fullPreview) shown?.let { b ->
        Dialog(onDismissRequest = { fullPreview = false }) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color.White).clickable { fullPreview = false }
                .verticalScroll(rememberScrollState()).padding(vertical = 12.dp), contentAlignment = Alignment.TopCenter) {
                Image(b.asImageBitmap(), "The whole slip", Modifier.fillMaxWidth(0.9f), contentScale = ContentScale.FillWidth, filterQuality = FilterQuality.Medium)
            }
        }
    }

    if (pickingDay) PickDateDialog(day, onPick = { d -> if (d != null && !d.isBefore(today)) day = d; pickingDay = false }, onDismiss = { pickingDay = false })

    if (picking) PrinterPicker(
        onPick = { SlipPrinter.save(ctx, it); printer = it; picking = false; status = "${it.name} saved. Tap Print." },
        onDismiss = { picking = false }
    )
}

/** The preview stops here so Print stays in view (print-top-v1). */
private val PREVIEW_MAX = 300.dp
private val DAY_CHIP = 56.dp
private val DAY_GAP = 6.dp

/**
 * Today, the next six days, and 📅 for a later date (slip-any-day-v1).
 * Every day chip is the same width. The window shows only whole chips and snaps to them, so nothing rests
 * half cut off. The calendar chip stays put at the end of the row.
 */
@Composable
private fun DayStrip(day: LocalDate, today: LocalDate, onPick: (LocalDate) -> Unit, onMore: () -> Unit) {
    val days = (0 until Slip.STRIP_DAYS).map { today.plusDays(it.toLong()) }
    val beyond = day !in days
    val stride = DAY_CHIP + DAY_GAP
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val room = (maxWidth - DAY_CHIP - DAY_GAP).coerceAtLeast(DAY_CHIP)
        var fit = ((room + DAY_GAP) / stride).toInt().coerceIn(1, days.size)
        var window = stride * fit - DAY_GAP
        if (window > room && fit > 1) {
            fit -= 1
            window = stride * fit - DAY_GAP
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DAY_GAP)) {
            val chips = rememberLazyListState()
            LazyRow(
                state = chips,
                modifier = Modifier.width(window),
                horizontalArrangement = Arrangement.spacedBy(DAY_GAP),
                flingBehavior = rememberSnapFlingBehavior(chips, SnapPosition.Start),
            ) {
                items(days, key = { it.toEpochDay() }) { d ->
                    DayTile(Slip.chipLabel(d, today), d.dayOfMonth.toString(), d == day, DAY_CHIP) { onPick(d) }
                }
            }
            DayTile(
                if (beyond) day.format(java.time.format.DateTimeFormatter.ofPattern("EEE", java.util.Locale.UK)) else "📅",
                if (beyond) day.dayOfMonth.toString() else "", beyond, DAY_CHIP, onMore
            )
        }
    }
}

/** Full-width Daily | Week switch at the top of the screen. */
@Composable
private fun ModeSwitch(options: List<String>, selected: Int, onPick: (Int) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(Surface1).border(1.dp, Outline, shape).padding(3.dp)) {
        options.forEachIndexed { i, o ->
            val on = i == selected
            Text(o, fontSize = 14.sp, color = if (on) Primary else Muted, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(if (on) PrimaryTint else Color.Transparent)
                    .semantics { this.selected = on; role = Role.Tab }.clickable { onPick(i) }.padding(vertical = 8.dp))
        }
    }
}

@Composable
private fun DayTile(top: String, num: String, on: Boolean, width: Dp? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val fixed = width != null
    Column(
        (if (width != null) Modifier.width(width) else Modifier)
            .clip(shape).background(if (on) PrimaryTint else Surface1).border(1.dp, if (on) Primary else Outline, shape)
            .semantics(mergeDescendants = true) { selected = on }.clickable(onClick = onClick).padding(horizontal = if (fixed) 2.dp else 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            top, fontSize = 12.sp, color = if (on) Primary else Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = if (fixed) Modifier.fillMaxWidth() else Modifier
        )
        if (num.isNotEmpty() || fixed) Text(
            num.ifEmpty { " " }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (on) Primary else TextMain,
            textAlign = TextAlign.Center, modifier = if (fixed) Modifier.fillMaxWidth() else Modifier
        )
    }
}

/** Scans for nearby Bluetooth devices, printers first, and lets you tap one. */
@Composable
internal fun PrinterPicker(onPick: (SlipPrinterInfo) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val found = remember { mutableStateListOf<SlipPrinterInfo>() }
    var scanning by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableStateOf(0) }
    LaunchedEffect(round) {
        scanning = true; error = null
        runCatching {
            withContext(Dispatchers.IO) {
                SlipPrinter.scan(ctx) { d -> scopeSafe { if (found.none { it.address == d.address }) found.add(d) } }
            }
        }.onFailure { error = it.message }
        scanning = false
    }
    val sorted = found.sortedByDescending { SlipPrinter.looksLikePrinter(it.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose your printer") },
        text = {
            Column {
                Text("Switch the printer on. It shows up here as something like M02 Pro.", fontSize = 13.sp, color = Muted)
                Spacer(Modifier.height(8.dp))
                error?.let { Text(it, color = Warn, fontSize = 13.sp) }
                sorted.forEach { d ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onPick(d) }.padding(vertical = 10.dp, horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(d.name, fontWeight = if (SlipPrinter.looksLikePrinter(d.name)) FontWeight.SemiBold else FontWeight.Normal)
                        Text(d.address.takeLast(5), fontSize = 12.sp, color = Muted, fontFamily = FontFamily.Monospace)
                    }
                }
                if (scanning) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.width(16.dp).height(16.dp), strokeWidth = 2.dp, color = Primary)
                    Text("  Looking…", fontSize = 13.sp, color = Muted)
                } else if (found.isEmpty() && error == null) Text("Nothing found.", fontSize = 13.sp, color = Muted)
            }
        },
        confirmButton = { if (!scanning) TextButton(onClick = { found.clear(); round++ }) { Text("Look again", color = Primary) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted) } }
    )
}

/** Scan results arrive on a Bluetooth thread; Compose state lists want the main thread. */
private fun scopeSafe(f: () -> Unit) = android.os.Handler(android.os.Looper.getMainLooper()).post(f)
