package uk.tomlowndes.capture

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---- Daily Brief (daily-brief-v1) ----

/** What the card and page know about today's brief. */
internal sealed class BriefState {
    object Loading : BriefState()
    /** None yet and it's before 06:45: the box gets first go. */
    object Waiting : BriefState()
    object Writing : BriefState()
    /** None and no Claude key: the page can't write one. */
    object NoClaude : BriefState()
    data class Ready(val doc: BriefDoc) : BriefState()
    /** [reading] when it was the vault that couldn't be read, so trying again reads it and never writes over one. */
    data class Failed(val message: String, val reading: Boolean = false) : BriefState()
}

/**
 * Today's brief from the vault. When there's none and it's past [DailyBrief.APP_FROM] (or [force]), the app writes its
 * own with one Claude call: the box's version, with the news, is used whenever it's there.
 */
internal fun loadOrWriteBrief(ctx: Context, prefs: AppPrefs, uri: Uri, weather: WeatherSummary?, force: Boolean = false, onWriting: () -> Unit = {}): BriefState {
    val v = appVault(ctx, uri)
    val now = LocalDateTime.now()
    val today = now.toLocalDate()
    if (!force) DailyBrief.load(v, today)?.let { return BriefState.Ready(it) }
    if (!force && !DailyBrief.appMayWrite(now)) return BriefState.Waiting
    if (claudeKey(ctx, prefs) == null) return BriefState.NoClaude
    onWriting()
    return runCatching {
        val on = runCatching { CalendarConfig.load(v) }.getOrNull().orEmpty().filter { it.enabled }.map { it.id }.toSet()
        val events = CalendarSync.cached(ctx).filter { it.id in on || it.id == AppEvents.CAL_ID }.flatMap { it.events }
        val tasks = VaultWriter(ctx, uri).listTasks()
        val input = DailyBrief.Input(
            now, tasks, events, weather ?: runCatching { WeatherFetch.today(ctx) }.getOrNull(),
            runCatching { loadInbox(ctx, uri).open(today) }.getOrDefault(emptyList()),
        )
        val base = DailyBrief.base(input)
        val reply = ask(ctx, prefs, DailyBrief.prompt(input, base, DayPlan.candidates(tasks, today, 10)), DailyBrief.system(prefs.assistantName), maxTokens = 3500L)
        val doc = DailyBrief.merge(base, reply)
        DailyBrief.save(v, doc)
        BriefMark.rewritten()
        BriefState.Ready(doc)
    }.getOrElse { BriefState.Failed(PhoneBrain.failure(prefs.assistantName, it, viaServer = false)) }
}

private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)

/** The stats, as on the email: free time, waiting on you. */
@Composable
private fun StatStrip(stats: List<BriefRow>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        stats.take(4).forEach { s ->
            Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Surface2).padding(horizontal = 9.dp, vertical = 8.dp)) {
                Text(s.text, fontSize = TextTitle, fontWeight = FontWeight.Bold, color = if (s.label.startsWith("waiting") && s.text != "0") Orange else TextMain, maxLines = 1)
                Text(s.label.uppercase(), fontSize = TextTiny, letterSpacing = 0.6.sp, color = Muted, lineHeight = 11.sp)
            }
        }
    }
}

/**
 * Marks the brief as read, or not (deck-arrange-v1). It outlives the page and remembers the answer, so the Deck's card
 * goes at once instead of coming back until the note has been written.
 */
internal object BriefMark {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val writing = Mutex()
    private var said by mutableStateOf<Pair<LocalDate, Boolean>?>(null)

    fun isRead(d: BriefDoc) = said?.takeIf { it.first == d.date }?.second ?: d.read

    fun set(ctx: Context, uri: Uri, d: BriefDoc, read: Boolean, onFail: suspend (Throwable) -> Unit) {
        val app = ctx.applicationContext
        said = d.date to read
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            writing.withLock { withContext(Dispatchers.IO) { runCatching { DailyBrief.markRead(appVault(app, uri), d.date, read) } } }
                .onFailure { said = null; onFail(it) }
        }
    }

    /** A brief written again is a new one to read. */
    fun rewritten() { said = null }
}

/** The brief on the Deck (deck-arrange-v1). It stays after it's opened or played, until it's marked as read. */
@Composable
internal fun DailyBriefCard(vault: Uri?, prefs: AppPrefs, weather: WeatherSummary?, refresh: Int, snack: SnackbarHostState, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<BriefState>(BriefState.Loading) }
    var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(vault, refresh, again) {
        val uri = vault ?: return@LaunchedEffect
        state = withContext(Dispatchers.IO) {
            runCatching { loadOrWriteBrief(ctx, prefs, uri, weather) { state = BriefState.Writing } }.getOrElse { BriefState.Failed("Couldn't read today's: ${it.message}", reading = true) }
        }
    }
    // Remembered for the next time the Deck opens, so a brief you've read doesn't show for a moment first.
    (state as? BriefState.Ready)?.doc?.let { d ->
        val read = BriefMark.isRead(d)
        LaunchedEffect(d.date, read) { DeckCache.setBriefRead(ctx, if (read) d.date.toString() else null) }
    }
    fun write() {
        val uri = vault ?: return
        scope.launch { state = withContext(Dispatchers.IO) { loadOrWriteBrief(ctx, prefs, uri, weather, force = true) { state = BriefState.Writing } } }
    }
    fun markRead(d: BriefDoc) {
        val uri = vault ?: return
        BriefMark.set(ctx, uri, d, true) { snack.showSnackbar("Couldn't save: ${it.message}") }
        scope.launch {
            if (snack.showSnackbar("Marked as read", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed)
                BriefMark.set(ctx, uri, d, false) { snack.showSnackbar("Couldn't save: ${it.message}") }
        }
    }
    when (val s = state) {
        // Says so rather than leaving a gap, which looked the same as a brief you'd read (deck-cards-v1).
        is BriefState.Loading -> if (vault != null && DeckCache.briefRead(ctx) != LocalDate.now().toString())
            RowSurface("Daily Brief", "Getting today's…", icon = "☀", modifier = Modifier.padding(bottom = 10.dp), onClick = onOpen)
        is BriefState.NoClaude -> RowSurface("Daily Brief", "None today. Turn on Claude in Settings and the app can write it.", icon = "☀", link = "Open ›", modifier = Modifier.padding(bottom = 10.dp), onClick = onOpen)
        is BriefState.Waiting -> RowSurface("Daily Brief", "Today's isn't written yet", icon = "☀", link = "Read ›", modifier = Modifier.padding(bottom = 10.dp), onClick = onOpen)
        is BriefState.Writing -> RowSurface("Daily Brief", "Writing today's…", icon = "☀", link = "Read ›", modifier = Modifier.padding(bottom = 10.dp), onClick = onOpen)
        is BriefState.Failed -> RowSurface("Daily Brief", s.message, icon = "☀", link = "Try again", modifier = Modifier.padding(bottom = 10.dp), onClick = { if (s.reading) again++ else write() })
        is BriefState.Ready -> if (!BriefMark.isRead(s.doc)) SurfaceCard(Modifier.padding(bottom = 10.dp), onClick = onOpen) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) { Text("☀", fontSize = TextTitle, color = Primary, modifier = Modifier.clearAndSetSemantics { }) }
                Column(Modifier.weight(1f)) {
                    Text("Daily Brief", fontSize = TextBody)
                    Text("Today's, not marked read", fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 2.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WideButton("Read", Modifier.weight(1f), onClick = onOpen)
                WideButton("✓ Mark as read", Modifier.weight(1f), primary = false, colour = TextMain) { markRead(s.doc) }
            }
        }
    }
}

/** The end of the brief: the button that takes it off the Deck, or what it did and a way back. */
@Composable
private fun MarkReadFoot(read: Boolean, onSet: (Boolean) -> Unit) {
    if (read) WideButton("Marked as read · Undo", Modifier.padding(top = 16.dp), primary = false) { onSet(false) }
    else WideButton("✓ Mark as read", Modifier.padding(top = 16.dp)) { onSet(true) }
    Text(if (read) "It's off the Deck until tomorrow's." else "It stays on the Deck until you tap this.", fontSize = TextSmall, color = Muted, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
}

/**
 * The Brief page (daily-brief-v1 #2–#4): every section of the morning email, the mini player pinned at the bottom and
 * the full player as a sheet. Ticking one of the Three things completes the matching task.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BriefScreen(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<BriefState>(BriefState.Loading) }
    var rev by remember { mutableIntStateOf(0) }
    var force by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(false) }
    var listen by remember { mutableStateOf(false) }
    var askRewrite by remember { mutableStateOf(false) }
    val ticked = remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(vault, rev) {
        val uri = vault ?: return@LaunchedEffect
        val f = force; force = false
        state = withContext(Dispatchers.IO) { loadOrWriteBrief(ctx, prefs, uri, null, force = f) { state = BriefState.Writing } }
        (state as? BriefState.Ready)?.doc?.let { d ->
            BriefPlayer.load(ctx, d, prefs) { scope.launch { withContext(Dispatchers.IO) { runCatching { DailyBrief.markHeard(appVault(ctx, uri), d.date) } } } }
            if (!d.opened) withContext(Dispatchers.IO) { runCatching { DailyBrief.markOpened(appVault(ctx, uri), d.date) } }
        }
    }
    fun tick(t: BriefThing) {
        val uri = vault ?: return
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val w = VaultWriter(ctx, uri)
                    val all = w.listTasks()
                    val match = all.firstOrNull { TaskViews.plainText(it).equals(t.title, true) }
                        ?: all.firstOrNull { TaskViews.plainText(it).contains(t.title, true) || t.title.contains(TaskViews.plainText(it), true) }
                        ?: error("Couldn't find \"${t.title}\" in your tasks")
                    match to w.completeTask(match, prefs.recurring)
                }
            }
            r.onFailure { snack.showSnackbar(it.message ?: "Failed") }
            r.onSuccess { (task, c) ->
                ticked.value = ticked.value + t.title
                if (snack.showSnackbar("Task completed", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                    withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).restoreTask(task, c) } }
                    ticked.value = ticked.value - t.title
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            PageHead(if (listen) "Listen" else "Daily Brief", onBack, sub = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK))) {
                HeadAction(if (listen) "Read" else "🎧 Listen") { listen = !listen }
            }
            when (val s = state) {
                is BriefState.Loading -> LoadingLine()
                is BriefState.Writing -> Row(Modifier.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(color = Primary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Text("Writing today's brief…", fontSize = TextSmall, color = Muted)
                }
                is BriefState.Waiting -> EmptyState("No brief yet", "The box writes it at 06:15, with the news. If it hasn't by ${DailyBrief.APP_FROM}, the app writes its own.", "Write it now") { force = true; rev++ }
                is BriefState.NoClaude -> EmptyState("No Daily Brief yet", "Turn on Claude from the phone in Settings, or set up the box, to get one.")
                is BriefState.Failed -> EmptyState("Couldn't write the brief", s.message, "Try again") { force = true; rev++ }
                is BriefState.Ready -> { if (listen) ListenBody(s.doc) else BriefBody(s.doc, ticked.value, ::tick, onLink = { url ->
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DailyBrief.cleanUrl(url))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }, onRewrite = { askRewrite = true })
                    MarkReadFoot(BriefMark.isRead(s.doc)) { read ->
                        vault?.let { uri -> BriefMark.set(ctx, uri, s.doc, read) { snack.showSnackbar("Couldn't save: ${it.message}") } }
                    }
                }
            }
            Box(Modifier.height(if (state is BriefState.Ready) 110.dp else 24.dp))
        }
        if (state is BriefState.Ready && BriefPlayer.queue.isNotEmpty()) Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 10.dp)) {
            MiniPlayer { sheet = true }
        }
    }
    if (sheet) ModalBottomSheet(onDismissRequest = { sheet = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Surface2) {
        PlayerSheet()
    }
    if (askRewrite) ModalBottomSheet(onDismissRequest = { askRewrite = false }, containerColor = Surface2) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text("Write today's brief again?", fontSize = TextTitle, fontWeight = FontWeight.Bold)
            Text("It's one Claude call and replaces this one" + (if ((state as? BriefState.Ready)?.doc?.news?.isNotEmpty() == true) ", without the box's news." else "."),
                fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WideButton("Cancel", Modifier.weight(1f), primary = false) { askRewrite = false }
                WideButton("Write again", Modifier.weight(1f)) { askRewrite = false; BriefPlayer.stop(); force = true; rev++ }
            }
        }
    }
}

@Composable
private fun BriefBody(d: BriefDoc, ticked: Set<String>, onTick: (BriefThing) -> Unit, onLink: (String) -> Unit, onRewrite: () -> Unit) {
    val opener = DailyBrief.cleanDisplay(d.opening.ifBlank { "A calm look at today." })
    Text(opener, fontSize = TextBody, lineHeight = 23.sp, color = TextMain)
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        d.weather?.let { w ->
            SurfaceCard(Modifier.weight(1f)) { Text(DailyBrief.cleanDisplay(w.label), fontSize = TextBody, fontWeight = FontWeight.SemiBold) }
        }
        val leave = d.today.firstOrNull()
        val stop = d.hardStop
        SurfaceCard(Modifier.weight(1f)) {
            Text(listOfNotNull(leave?.let { "Leave ${it.label}" }, stop?.let { "Stop ${it.label}" }).joinToString(" · ").ifEmpty { "No hard stop" },
                fontSize = TextBody, fontWeight = FontWeight.SemiBold)
        }
    }
    if (d.comingUp.isNotEmpty()) {
        SectionLabel("Coming up")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            d.comingUp.forEach { r -> RowSurface(DailyBrief.cleanDisplay(r.text), r.label, icon = "📅") }
        }
    }
    d.email?.takeUnless { it.isEmpty }?.let { EmailCard(it) }
    if (d.tldr.isNotEmpty()) TldrCard(d.tldr)
    val picks = DailyBrief.calmPicks(d)
    if (picks.isNotEmpty()) {
        QuietLabel("Today's ${picks.size} calm picks", "No overdue nag")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            picks.forEach { t ->
                val done = t.title in ticked
                SurfaceCard(onClick = if (done) null else ({ onTick(t) })) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t.title, fontSize = TextBody, color = if (done) Muted else TextMain, modifier = Modifier.weight(1f),
                            textDecoration = if (done) TextDecoration.LineThrough else null)
                        Text(t.area, fontSize = TextSmall, color = Muted)
                    }
                    val step = DailyBrief.firstStep(t)
                    if (step.isNotBlank()) Text(DailyBrief.cleanDisplay(step), fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
    val links = DailyBrief.calmLinks(d)
    if (links.isNotEmpty()) {
        QuietLabel("Worth reading", "${links.size} max")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            links.forEach { n -> RowSurface(n.title, n.url.substringAfter("://").substringBefore("/").ifBlank { n.line }, link = "Open ›", onClick = { onLink(n.url) }) }
        }
    }
    AddLink("Write again", Modifier.padding(top = 6.dp), onRewrite)
}

/** A section heading with a quiet word on the right. */
@Composable
private fun QuietLabel(text: String, right: String) =
    Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { GroupLabel(text) }
        Text(right, fontSize = TextSmall, color = Muted)
    }

/** Email card: last-24-hours stats, compact inbox rows, then leftover count and the sorter tally. */
@Composable
private fun EmailCard(email: BriefEmail) {
    SectionLabel("Email")
    SurfaceCard {
        if (email.stats.isNotBlank()) {
            Text(email.stats, fontSize = TextCaption, color = Muted, lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
        }
        email.items.forEachIndexed { i, m ->
            if (i > 0) HorizontalDivider(color = Outline, modifier = Modifier.padding(vertical = 8.dp))
            else if (email.stats.isBlank()) Box(Modifier.height(8.dp))
            Text(m.sender, fontSize = TextBody, fontWeight = FontWeight.Bold, color = TextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (m.subject.isNotBlank()) {
                Text(m.subject, fontSize = TextSmall, color = TextMain, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
            }
            if (m.summary.isNotBlank()) {
                Text(m.summary, fontSize = TextCaption, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
            }
        }
        val footer = DailyBrief.emailFooter(email)
        if (footer.isNotEmpty()) {
            footer.forEachIndexed { i, line ->
                Text(line, fontSize = TextCaption, color = Muted, lineHeight = 17.sp, modifier = Modifier.padding(top = if (i == 0) 10.dp else 3.dp))
            }
        }
    }
}

/** TLDR card: edition label, bold headline (two lines max), muted why-it-matters on one line. */
@Composable
private fun TldrCard(items: List<BriefTldr>) {
    SectionLabel("TLDR")
    SurfaceCard {
        items.forEachIndexed { i, row ->
            if (i > 0) HorizontalDivider(color = Outline, modifier = Modifier.padding(vertical = 8.dp))
            if (row.edition.isNotBlank()) {
                Text(row.edition, fontSize = TextCaption, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                row.headline, fontSize = TextBody, fontWeight = FontWeight.Bold, color = TextMain,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = if (row.edition.isNotBlank()) 2.dp else 0.dp),
            )
            if (row.why.isNotBlank()) {
                Text(row.why, fontSize = TextCaption, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
            }
        }
    }
}

@Composable
private fun ListenBody(d: BriefDoc) {
    val script = DailyBrief.listenScript(d).map { DailyBrief.cleanDisplay(it) }
    val total = DailyBrief.length(script, BriefPlayer.speed)
    SurfaceCard {
        Text("Morning brief · ${d.date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))}", fontSize = TextBody, fontWeight = FontWeight.SemiBold)
        Text("One concise script · never repeated 3×", fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Surface2)) {
            val f = if (BriefPlayer.total == 0) 0f else BriefPlayer.elapsed.toFloat() / BriefPlayer.total
            Box(Modifier.fillMaxWidth(f.coerceIn(0f, 1f)).height(4.dp).clip(CircleShape).background(Primary))
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(mmss(BriefPlayer.elapsed), fontSize = TextCaption, color = Muted)
            Text(total, fontSize = TextCaption, color = Muted)
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Text("-15s", color = Muted, modifier = Modifier.clip(CircleShape).background(Surface2).clickable { BriefPlayer.skip(-15) }.padding(horizontal = 12.dp, vertical = 8.dp))
            Box(Modifier.size(52.dp).clip(CircleShape).background(Primary).clickable { BriefPlayer.toggle() }, contentAlignment = Alignment.Center) {
                Text(if (BriefPlayer.playing) "❚❚" else "▶", color = OnPrimary, fontWeight = FontWeight.Bold)
            }
            Text("+15s", color = Muted, modifier = Modifier.clip(CircleShape).background(Surface2).clickable { BriefPlayer.skip(15) }.padding(horizontal = 12.dp, vertical = 8.dp))
            Text(BriefPlayer.speedLabel(BriefPlayer.speed), color = Primary, modifier = Modifier.clip(CircleShape).background(PrimaryTint).clickable { BriefPlayer.cycleSpeed() }.padding(horizontal = 12.dp, vertical = 8.dp))
        }
    }
    SectionLabel("Transcript")
    SurfaceCard {
        script.forEach { line -> Text(line, fontSize = TextBody, lineHeight = 21.sp, color = TextMain, modifier = Modifier.padding(bottom = 8.dp)) }
    }
}

/** The mini player pinned under the page: play/pause, the chapter being read, progress, next chapter. */
@Composable
private fun MiniPlayer(onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Surface2).border(1.dp, Outline, RoundedCornerShape(18.dp))
            .clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        PlayButton(38)
        Column(Modifier.weight(1f)) {
            Text(BriefPlayer.chapterTitle, fontSize = TextSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text("${mmss(BriefPlayer.elapsed)} / ${mmss(BriefPlayer.total)} · ${if (BriefPlayer.full) "Full" else "Short"} · ${BriefPlayer.speedLabel(BriefPlayer.speed)}",
                fontSize = TextCaption, color = Muted)
            Progress(Modifier.padding(top = 6.dp))
        }
        Text("⏭", fontSize = TextBody, color = Muted, modifier = Modifier.clip(CircleShape).clickable { BriefPlayer.next() }.padding(6.dp))
    }
}

@Composable
private fun PlayButton(size: Int) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(Primary).clickable { BriefPlayer.toggle() }, contentAlignment = Alignment.Center) {
        Text(if (BriefPlayer.playing) "❚❚" else "▶", color = OnPrimary, fontSize = (size / 3).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Progress(modifier: Modifier = Modifier) {
    val total = BriefPlayer.total.coerceAtLeast(1)
    Box(modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)).background(Outline)) {
        Box(Modifier.fillMaxWidth((BriefPlayer.elapsed.toFloat() / total).coerceIn(0f, 1f)).fillMaxHeight().background(Primary))
    }
}


@Composable
private fun Seg(options: List<String>, selected: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    Row(modifier.clip(CircleShape).background(Bg).border(1.dp, Outline, CircleShape).padding(3.dp)) {
        options.forEachIndexed { i, o ->
            Text(o, fontSize = TextCaption, textAlign = TextAlign.Center, color = if (i == selected) Primary else Muted, fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.weight(1f).clip(CircleShape).background(if (i == selected) PrimaryTint else Color.Transparent).clickable { onPick(i) }.padding(vertical = 6.dp))
        }
    }
}

/** The full player (daily-brief-v1 #4): Short or Full, progress, ⏮ ⏯ ⏭ by chapter, speed and the chapter list. */
@Composable
internal fun PlayerSheet() {
    val ctx = LocalContext.current
    val d = BriefPlayer.doc ?: return
    val chapters = d.chapters
    val starts = DailyBrief.starts(chapters)
    Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Daily Brief", fontSize = TextTitle, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("Phone voice", fontSize = TextCaption, color = Muted)
        }
        Seg(listOf("Short · ${DailyBrief.length(d.shortLines)}", "Full · ${DailyBrief.length(DailyBrief.fullQueue(d).map { it.second })}"),
            if (BriefPlayer.full) 1 else 0, Modifier.fillMaxWidth().padding(top = 12.dp)) { BriefPlayer.setFull(ctx, it == 1) }
        Progress(Modifier.padding(top = 16.dp))
        Row(Modifier.fillMaxWidth().padding(top = 5.dp)) {
            Text(mmss(BriefPlayer.elapsed), fontSize = TextCaption, color = Muted, modifier = Modifier.weight(1f))
            Text("−" + mmss((BriefPlayer.total - BriefPlayer.elapsed).coerceAtLeast(0)), fontSize = TextCaption, color = Muted)
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text("⏮", fontSize = TextTitle, modifier = Modifier.clip(CircleShape).clickable { BriefPlayer.previous() }.padding(10.dp))
            Box(Modifier.width(22.dp))
            PlayButton(58)
            Box(Modifier.width(22.dp))
            Text("⏭", fontSize = TextTitle, modifier = Modifier.clip(CircleShape).clickable { BriefPlayer.next() }.padding(10.dp))
        }
        Seg(BriefPlayer.SPEEDS.map { BriefPlayer.speedLabel(it) }, BriefPlayer.SPEEDS.indexOf(BriefPlayer.speed).coerceAtLeast(1), Modifier.fillMaxWidth().padding(horizontal = 30.dp, vertical = 4.dp)) {
            BriefPlayer.setSpeed(ctx, BriefPlayer.SPEEDS[it])
        }
        Box(Modifier.height(8.dp))
        chapters.forEachIndexed { i, c ->
            val on = BriefPlayer.full && i == BriefPlayer.chapter && BriefPlayer.index >= 0
            val done = BriefPlayer.full && BriefPlayer.index >= 0 && i < BriefPlayer.chapter
            if (i > 0) HorizontalDivider(color = Outline)
            Row(Modifier.fillMaxWidth().clickable { BriefPlayer.playChapter(i) }.padding(horizontal = 4.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", fontSize = TextCaption, color = Muted, modifier = Modifier.width(22.dp))
                Text((if (on) "▸ " else if (done) "✓ " else "") + c.title, fontSize = TextBody, modifier = Modifier.weight(1f),
                    color = if (on) Primary else if (done) Muted else TextMain, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                Text(mmss((starts[i] / BriefPlayer.speed).toInt()), fontSize = TextCaption, color = Muted)
            }
        }
    }
}
