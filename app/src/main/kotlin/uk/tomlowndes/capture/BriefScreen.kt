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
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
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
    data class Failed(val message: String) : BriefState()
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
                Text(s.label.uppercase(), fontSize = TextCaption, fontFamily = FontFamily.Monospace, letterSpacing = 0.6.sp, color = Muted, lineHeight = 11.sp)
            }
        }
    }
}

@Composable
private fun Pill(text: String, primary: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text, fontSize = TextBody, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        color = if (primary) OnPrimary else TextMain,
        modifier = modifier.clip(CircleShape).background(if (primary) Primary else Color.Transparent)
            .border(1.dp, if (primary) Primary else Outline, CircleShape).clickable(onClick = onClick).padding(vertical = 11.dp)
    )
}

/**
 * The brief as one row on the Deck (daily-flow-v2): tap to read, ▶ to play. Once heard or opened it says so and stays,
 * so it's easy to go back to.
 */
@Composable
internal fun DailyBriefCard(vault: Uri?, prefs: AppPrefs, weather: WeatherSummary?, refresh: Int, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<BriefState>(BriefState.Loading) }
    LaunchedEffect(vault, refresh) {
        val uri = vault ?: return@LaunchedEffect
        state = withContext(Dispatchers.IO) { loadOrWriteBrief(ctx, prefs, uri, weather) { state = BriefState.Writing } }
    }
    fun heard(uri: Uri, d: BriefDoc) {
        scope.launch { withContext(Dispatchers.IO) { runCatching { DailyBrief.markHeard(appVault(ctx, uri), d.date) } } }
        state = BriefState.Ready(d.copy(heard = true))
    }
    val s = state
    if (s is BriefState.Loading || s is BriefState.NoClaude) return
    val d = (s as? BriefState.Ready)?.doc
    // Quiet pill (v2): optional, and gone for the rest of the day once heard or opened.
    if (d != null && (d.heard || d.opened) && !BriefPlayer.playing) return
    fun write() {
        val uri = vault ?: return
        scope.launch { state = withContext(Dispatchers.IO) { loadOrWriteBrief(ctx, prefs, uri, weather, force = true) { state = BriefState.Writing } } }
    }
    val label = when (s) {
        is BriefState.Waiting -> "Daily Brief · 60s · optional"
        is BriefState.Writing -> "Writing today's brief…"
        is BriefState.Failed -> s.message
        is BriefState.Ready -> "Daily Brief · 60s · optional"
        else -> return
    }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(14.dp)).background(Surface1)
            .border(1.dp, Outline, RoundedCornerShape(14.dp))
            .clickable(onClick = if (s is BriefState.Failed) ({ write() }) else onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(Amber))
        Text(label, fontSize = TextBody, color = TextMain, modifier = Modifier.weight(1f).padding(start = 10.dp), maxLines = 1)
        Text(if (s is BriefState.Failed) "Try again" else "Read · ×", fontSize = TextSmall, color = Muted)
    }
}

/** A section heading with ▶ to play from its chapter; [now] highlights the one being read. */
@Composable
private fun BriefLabel(text: String, chapter: Int?, start: String?, now: Boolean) {
    Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), fontSize = TextCaption, fontFamily = FontFamily.Monospace, letterSpacing = 1.4.sp, color = if (now) Primary else Muted, modifier = Modifier.weight(1f))
        if (chapter != null) Text(if (now) "▶ playing" else "▶ ${start.orEmpty()}".trim(), fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Primary,
            modifier = Modifier.clip(CircleShape).background(PrimaryTint).clickable { BriefPlayer.playChapter(chapter) }.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

private fun energyColour(area: String): Pair<Color, Color> = when {
    area.contains("job", true) -> Orange to Color(0xFF221A12)
    area.contains("portfolio", true) || area.contains("design", true) -> Primary to Color(0xFF141C2E)
    area.contains("home", true) -> Green to Color(0xFF14231D)
    else -> Purple to VioletTint
}

private fun newsColour(cat: String): Color = when {
    cat.contains("design", true) -> Pink
    cat.contains("ai", true) -> Purple
    cat.contains("sec", true) -> Warn
    else -> Teal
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
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("‹", color = Muted, fontSize = TextTitle, modifier = Modifier.clickable(onClick = onBack).padding(end = 10.dp, top = 2.dp, bottom = 2.dp))
                Column(Modifier.weight(1f)) {
                    Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)).uppercase(Locale.UK), fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Faint, letterSpacing = 1.sp)
                    Text(if (listen) "Listen" else "Daily Brief", fontSize = TextTitle, fontWeight = FontWeight.Bold)
                }
                Text(if (listen) "Read" else "Listen", fontSize = TextSmall, fontWeight = FontWeight.SemiBold, color = Amber,
                    modifier = Modifier.clip(CircleShape).background(AmberTint).clickable { listen = !listen }.padding(horizontal = 12.dp, vertical = 8.dp))
            }
            when (val s = state) {
                is BriefState.Loading -> {}
                is BriefState.Writing -> Row(Modifier.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(color = Primary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Text("Writing today's brief…", fontSize = TextSmall, color = Muted)
                }
                is BriefState.Waiting -> Column(Modifier.padding(vertical = 14.dp)) {
                    Text("The box writes it at 06:15, with the news. If it hasn't by ${DailyBrief.APP_FROM}, the app writes its own.", fontSize = TextBody, color = Muted)
                    Pill("Write it now", true, Modifier.fillMaxWidth().padding(top = 12.dp)) { force = true; rev++ }
                }
                is BriefState.NoClaude -> Text("Turn on Claude from the phone in Settings, or set up the box, to get a Daily Brief.", fontSize = TextBody, color = Muted, modifier = Modifier.padding(vertical = 14.dp))
                is BriefState.Failed -> Column(Modifier.padding(vertical = 14.dp)) {
                    Text(s.message, fontSize = TextSmall, color = Warn)
                    Pill("Try again", false, Modifier.fillMaxWidth().padding(top = 12.dp)) { force = true; rev++ }
                }
                is BriefState.Ready -> if (listen) ListenBody(s.doc) else BriefBody(s.doc, ticked.value, ::tick, onLink = { url ->
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DailyBrief.cleanUrl(url))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }, onRewrite = { askRewrite = true })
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
                Pill("Cancel", false, Modifier.weight(1f)) { askRewrite = false }
                Pill("Write again", true, Modifier.weight(1f)) { askRewrite = false; BriefPlayer.stop(); force = true; rev++ }
            }
        }
    }
}

@Composable
private fun BriefBody(d: BriefDoc, ticked: Set<String>, onTick: (BriefThing) -> Unit, onLink: (String) -> Unit, onRewrite: () -> Unit) {
    val opener = DailyBrief.cleanDisplay(d.opening.ifBlank { "A calm look at today." })
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(16.dp)).background(Surface1)
            .border(1.dp, Outline, RoundedCornerShape(16.dp)).padding(14.dp)
    ) {
        Box(Modifier.width(28.dp).height(3.dp).clip(CircleShape).background(Amber))
        Text(opener, fontSize = TextBody, lineHeight = 23.sp, color = TextMain, modifier = Modifier.padding(top = 10.dp))
    }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        d.weather?.let { w ->
            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Surface1).border(1.dp, Outline, RoundedCornerShape(14.dp)).padding(12.dp)) {
                Text(DailyBrief.cleanDisplay(w.label), fontSize = TextBody, fontWeight = FontWeight.SemiBold, color = TextMain)
            }
        }
        val leave = d.today.firstOrNull()
        val stop = d.hardStop
        Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Surface1).border(1.dp, Outline, RoundedCornerShape(14.dp)).padding(12.dp)) {
            Text(
                listOfNotNull(leave?.let { "Leave ${it.label}" }, stop?.let { "Stop ${it.label}" }).joinToString(" · ").ifEmpty { "No hard stop" },
                fontSize = TextBody, fontWeight = FontWeight.SemiBold, color = TextMain
            )
        }
    }
    if (d.comingUp.isNotEmpty()) {
        Text("COMING UP", fontSize = TextCaption, letterSpacing = 1.1.sp, color = Faint, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface1)
                .border(1.dp, Outline, RoundedCornerShape(14.dp)).padding(14.dp)
        ) {
            d.comingUp.forEach { r ->
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(color = TextMain, fontWeight = FontWeight.Bold)) { append(r.label) }
                    append("  ·  ${DailyBrief.cleanDisplay(r.text)}")
                }, fontSize = TextSmall, color = Muted, lineHeight = 20.sp, modifier = Modifier.padding(vertical = 3.dp))
            }
        }
    }
    d.email?.takeUnless { it.isEmpty }?.let { EmailCard(it) }
    val picks = DailyBrief.calmPicks(d)
    if (picks.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("TODAY'S ${picks.size} CALM PICKS", fontSize = TextCaption, letterSpacing = 1.1.sp, color = Faint, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("No overdue nag", fontSize = TextCaption, color = Faint)
        }
        picks.forEach { t ->
            val done = t.title in ticked
            Column(
                Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(Surface1)
                    .border(1.dp, Outline, RoundedCornerShape(14.dp)).clickable(enabled = !done) { onTick(t) }.padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t.title, fontSize = TextBody, fontWeight = FontWeight.SemiBold, color = if (done) Muted else TextMain, modifier = Modifier.weight(1f),
                        textDecoration = if (done) TextDecoration.LineThrough else null)
                    Text(t.area.uppercase(Locale.UK), fontSize = TextCaption, color = Faint, letterSpacing = 0.8.sp)
                }
                val step = DailyBrief.firstStep(t)
                if (step.isNotBlank()) Text(DailyBrief.cleanDisplay(step), fontSize = TextSmall, color = Amber, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
    val links = DailyBrief.calmLinks(d)
    if (links.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("WORTH READING", fontSize = TextCaption, letterSpacing = 1.1.sp, color = Faint, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("${links.size} MAX", fontSize = TextCaption, color = Faint)
        }
        links.forEach { n ->
            Column(
                Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(Surface1)
                    .border(1.dp, Outline, RoundedCornerShape(14.dp)).clickable { onLink(n.url) }.padding(14.dp)
            ) {
                Text(n.title, fontSize = TextBody, fontWeight = FontWeight.SemiBold, color = TextMain)
                Text(n.url.substringAfter("://").substringBefore("/").ifBlank { n.line }, fontSize = TextCaption, color = Muted, modifier = Modifier.padding(top = 3.dp))
            }
        }
    }
    Text("Write again", fontSize = TextCaption, color = Muted, modifier = Modifier.padding(top = 12.dp).clickable(onClick = onRewrite))
}

/** Email card: last-24-hours stats, compact inbox rows, then leftover count and the sorter tally. */
@Composable
private fun EmailCard(email: BriefEmail) {
    Text("EMAIL", fontSize = TextCaption, letterSpacing = 1.1.sp, color = Faint, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface1)
            .border(1.dp, Outline, RoundedCornerShape(14.dp)).padding(14.dp)
    ) {
        Text("Email", fontSize = TextBody, fontWeight = FontWeight.SemiBold, color = TextMain)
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

@Composable
private fun ListenBody(d: BriefDoc) {
    val script = DailyBrief.listenScript(d).map { DailyBrief.cleanDisplay(it) }
    val total = DailyBrief.length(script, BriefPlayer.speed)
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(16.dp)).background(Surface1)
            .border(1.dp, Outline, RoundedCornerShape(16.dp)).padding(14.dp)
    ) {
        Text("Morning brief · ${d.date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))}", fontSize = TextBody, fontWeight = FontWeight.SemiBold)
        Text("One concise script · never repeated 3×", fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Surface2)) {
            val f = if (BriefPlayer.total == 0) 0f else BriefPlayer.elapsed.toFloat() / BriefPlayer.total
            Box(Modifier.fillMaxWidth(f.coerceIn(0f, 1f)).height(4.dp).clip(CircleShape).background(Amber))
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(mmss(BriefPlayer.elapsed), fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted)
            Text(total, fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted)
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Text("-15s", color = Muted, modifier = Modifier.clip(CircleShape).background(Surface2).clickable { BriefPlayer.skip(-15) }.padding(horizontal = 12.dp, vertical = 8.dp))
            Box(Modifier.size(52.dp).clip(CircleShape).background(Amber).clickable { BriefPlayer.toggle() }, contentAlignment = Alignment.Center) {
                Text(if (BriefPlayer.playing) "❚❚" else "▶", color = OnPrimary, fontWeight = FontWeight.Bold)
            }
            Text("+15s", color = Muted, modifier = Modifier.clip(CircleShape).background(Surface2).clickable { BriefPlayer.skip(15) }.padding(horizontal = 12.dp, vertical = 8.dp))
            Text(BriefPlayer.speedLabel(BriefPlayer.speed), color = Amber, modifier = Modifier.clip(CircleShape).background(AmberTint).clickable { BriefPlayer.cycleSpeed() }.padding(horizontal = 12.dp, vertical = 8.dp))
        }
    }
    Text("TRANSCRIPT", fontSize = TextCaption, letterSpacing = 1.1.sp, color = Faint, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1).border(1.dp, Outline, RoundedCornerShape(16.dp)).padding(14.dp)) {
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
                fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted)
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
            Text(mmss(BriefPlayer.elapsed), fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted, modifier = Modifier.weight(1f))
            Text("−" + mmss((BriefPlayer.total - BriefPlayer.elapsed).coerceAtLeast(0)), fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted)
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
                Text("${i + 1}", fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted, modifier = Modifier.width(22.dp))
                Text((if (on) "▸ " else if (done) "✓ " else "") + c.title, fontSize = TextBody, modifier = Modifier.weight(1f),
                    color = if (on) Primary else if (done) Muted else TextMain, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                Text(mmss((starts[i] / BriefPlayer.speed).toInt()), fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted)
            }
        }
    }
}
