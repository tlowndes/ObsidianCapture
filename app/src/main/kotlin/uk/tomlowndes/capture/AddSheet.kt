package uk.tomlowndes.capture

import android.app.TimePickerDialog
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Counts writes made from outside a screen (the add sheet), so the screen underneath reads the vault again. */
internal object VaultEdits {
    var rev by mutableIntStateOf(0)
}

private val HM = DateTimeFormatter.ofPattern("HH:mm")
private val ONLY_A_LINK = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)

private fun asUrl(text: String) = if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(text)) text else "https://$text"

/**
 * The ＋ sheet (daily-flow-v2): opens over whatever you're on with the keyboard up, shows what it understood as you
 * type, and closes when you add. Priority, repeat, tags, place and print wait under Details; event, idea, explore and
 * link are under the first chip. [scope] belongs to the app, so a save and its Undo outlive the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddSheet(
    vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, scope: CoroutineScope,
    onSnap: () -> Unit = {}, onClose: () -> Unit, startNote: Boolean = false,
) {
    val ctx = LocalContext.current
    // Anything typed and not added is still here next time.
    var text by remember { mutableStateOf(prefs.draft(DRAFT)) }
    var link by remember { mutableStateOf(false) }
    var kindPick by remember { mutableStateOf(if (startNote) LogKind.NOTE else LogKind.TASK) }
    var kinds by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    // "＋ Add on this day" from Month view starts with that date picked.
    var due by remember { mutableStateOf(CapturePreset.date) }
    var minutes by remember { mutableStateOf<Int?>(null) }
    var repeat by remember { mutableStateOf<String?>(null) }
    var priority by remember { mutableStateOf(Priority.NONE) }
    var picked by remember { mutableStateOf<List<String>>(emptyList()) }
    var printNow by remember { mutableStateOf(prefs.capturePrintNow) }
    var picking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // Shown in the sheet itself, because the sheet covers the snackbar.
    var problem by remember { mutableStateOf<String?>(null) }
    // Event details (capture-compact-v3).
    var evTime by remember { mutableStateOf<LocalTime?>(null) }
    var evMinutes by remember { mutableStateOf<Int?>(60) }
    var evPlace by remember { mutableStateOf("") }
    var evAddress by remember { mutableStateOf("") }
    var evNote by remember { mutableStateOf("") }
    var evProton by remember { mutableStateOf(prefs.eventsToProton) }
    // Idea: the project it belongs to. Explore: a link to start from.
    var ideaProject by remember { mutableStateOf<String?>(null) }
    var exploreLink by remember { mutableStateOf("") }
    var waiting by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        CapturePreset.date = null
        waiting = withContext(Dispatchers.IO) { PhoneOutbox.pendingCount(ctx) }
    }

    val today = LocalDate.now()
    // A pasted link on its own is for Read later, without picking anything.
    val asLink = link || (kindPick == LogKind.TASK && ONLY_A_LINK.matches(text.trim()))
    val entry = RapidLog.parse(text, today, kindPick)
    // ★ typed or scanned is a task with High priority; the sheet shows it as a task.
    val kind = if (entry.kind == LogKind.PRIORITY) LogKind.TASK else entry.kind
    val shownDue = due ?: entry.due
    val shownMinutes = minutes ?: entry.minutes
    val shownPriority = if (priority == Priority.NONE && entry.kind == LogKind.PRIORITY) Priority.HIGH else priority
    val tagData = rememberTagData(vault)
    val places = rememberPlaces(vault).first
    val typedTags = if (asLink) emptyList() else Tags.inText(text)
    val canAdd = !busy && (if (asLink) text.isNotBlank() else entry.text.isNotBlank())

    fun toggleTag(tag: String) {
        when (tag) {
            in typedTags -> text = Tags.remove(text, tag)
            in picked -> picked = picked - tag
            else -> picked = picked + tag
        }
    }

    fun say(message: String, undo: ((VaultWriter) -> Unit)? = null) {
        scope.launch {
            val r = snack.showSnackbar(message, if (undo != null) "Undo" else null, duration = SnackbarDuration.Short)
            val uri = vault
            if (undo != null && uri != null && r == SnackbarResult.ActionPerformed) {
                withContext(Dispatchers.IO) { runCatching { undo(VaultWriter(ctx, uri)) } }
                    .onFailure { snack.showSnackbar("Couldn't undo: ${it.message}") }
                VaultEdits.rev++
            }
        }
    }

    fun added() { prefs.setDraft(DRAFT, ""); VaultEdits.rev++; onClose() }

    fun saveEvent(uri: Uri) {
        val tag = Errands.tags(evPlace).firstOrNull()
        val place = evAddress.trim().ifEmpty { null } ?: tag?.let { t -> places.firstOrNull { it.tag == t }?.label ?: t }
        val e = AppEvent(shownDue ?: today, Tags.withTags(entry.text, picked).trim(), evTime,
            if (evTime != null) evMinutes else null, place, evNote.trim().ifEmpty { null })
        val proton = evProton
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val v = appVault(ctx, uri)
                    AppEvents.add(v, e)
                    // Add to Proton Calendar (events-to-proton-v1): the box emails an invite, Tom taps Yes.
                    if (proton) InboxSort.askCalendar(v, AppEvents.ask(e))
                    runCatching { CalendarSync.refreshApp(ctx, uri) }
                }
            }
            busy = false
            r.onSuccess {
                added()
                say("Event added for ${TaskOps.dayWord(e.date, today)}" + (e.time?.let { " at ${it.format(HM)}" } ?: "") + if (proton) " · Proton invite on its way" else "")
            }.onFailure { problem = "Couldn't save the event: ${it.message ?: "try again"}" }
        }
    }

    /** A – note line: one line at the end of Inbox.md. */
    fun saveNote(uri: Uri) {
        val line = "- " + Tags.withTags(entry.text, picked).replace("\n", " ")
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).appendInbox(listOf(line)) } }
            busy = false
            if (r.isFailure) PhoneOutbox.keepLines(ctx, listOf(line))
            added()
            say(if (r.isSuccess) "Note logged" else KEPT)
        }
    }

    /** The page is fetched before it's saved, which can take a few seconds, so the sheet closes first. */
    fun saveLink(uri: Uri) {
        val url = asUrl(text.trim())
        val tags = picked
        prefs.setDraft(DRAFT, "")
        onClose()
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { ReadLater.save(ctx, uri, url, null, tags) } }
            if (r.isFailure) PhoneOutbox.keepLink(ctx, url, tags)
            say(r.fold({ full -> if (full) "Saved page to Read It Later" else "Saved link only (couldn't fetch the page)" }, { KEPT }))
        }
    }

    fun saveTask(uri: Uri) {
        // Ideas and explores are tasks with their tag, so they show in the task list (capture-compact-v3).
        val value = RapidLog.withKindTag(entry.text.trim(), entry.kind) +
            (if (kind == LogKind.IDEA) ideaProject?.let { " [[$it]]" }.orEmpty() else "") +
            (if (kind == LogKind.EXPLORE) exploreLink.trim().let { if (it.isEmpty()) "" else " $it" } else "")
        val rule = repeat
        // A repeating task needs a first date for the series to count from.
        val day = shownDue ?: if (rule != null) today else null
        val print = printNow && kind == LogKind.TASK
        val line = (Tags.withTags(value, picked.filter { it !in typedTags }) + (shownMinutes?.let { " ⏱ ${it}m" } ?: "") + (rule?.let { " 🔁 $it" } ?: ""))
            .let { if (shownPriority != Priority.NONE) Priority.with(it, shownPriority) else it }
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { addTask(ctx, uri, value, line, day) } }
            busy = false
            added()
            val item = r.getOrElse {
                PhoneOutbox.keepTask(ctx, line, day?.toString())
                say(KEPT)
                return@launch
            }
            val undo: ((VaultWriter) -> Unit)? = item?.let { t -> { w: VaultWriter -> w.deleteTask(t); Unit } }
            val what = when (kind) { LogKind.IDEA -> "Idea added"; LogKind.EXPLORE -> "Added to explore"; else -> "Added" } +
                (day?.let { " for ${TaskOps.dayWord(it, today)}" } ?: "")
            if (!print) { say(what, undo); return@launch }
            if (item == null) { say("$what. Couldn't find it to print, use ▤ on its row"); return@launch }
            val pr = runCatching { TicketPrint.print(ctx, uri, listOf(item)) }
            VaultEdits.rev++
            say(pr.fold({ TicketMarks.warning ?: "$what and printed. It's on the rail" }, { "$what. Couldn't print: ${it.message}" }))
        }
    }

    fun submit() {
        if (!canAdd) return
        val uri = vault ?: run { problem = "Pick your vault folder in Settings first"; return }
        problem = null
        if (asLink) { saveLink(uri); return }
        busy = true
        when (kind) {
            LogKind.EVENT -> saveEvent(uri)
            LogKind.NOTE -> saveNote(uri)
            else -> saveTask(uri)
        }
    }

    /** Keeps what was typed when the sheet is swiped away. */
    fun close() { prefs.setDraft(DRAFT, text); onClose() }

    ModalBottomSheet(
        onDismissRequest = { close() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Surface1, scrimColor = Color.Black.copy(alpha = 0.6f)
    ) {
        // The sheet is its own window, so the box can only take focus once that has opened.
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) { delay(120); runCatching { focus.requestFocus() }; keyboard?.show() }
        Column(Modifier.padding(horizontal = 16.dp).imePadding()) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                // Six labelled types in a 3x2 grid (capture polish). Read later is a link: it saves the pasted page.
                val types = listOf(
                    Triple(LogKind.TASK, "✓", "Task"), Triple(LogKind.EVENT, "◷", "Event"), Triple(LogKind.IDEA, "☆", "Idea"),
                    Triple(LogKind.EXPLORE, "▢", "Explore"), Triple(LogKind.NOTE, "✎", "Note"), Triple(LogKind.TASK, "🔖", "Read later"),
                )
                Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    types.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEachIndexed { _, (k, icon, name) ->
                                val later = name == "Read later"
                                val on = if (later) asLink else !asLink && kindPick == k
                                Column(
                                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (on) PrimaryTint else Surface1)
                                        .border(if (on) 2.dp else 1.dp, if (on) Primary else Outline, RoundedCornerShape(14.dp))
                                        .clickable { if (later) { link = true; kindPick = LogKind.TASK } else { link = false; kindPick = k } }
                                        .padding(vertical = 10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(icon, fontSize = TextTitle, color = if (on) Primary else Muted)
                                    Text(name, fontSize = TextSmall, fontWeight = FontWeight.SemiBold, color = TextMain, modifier = Modifier.padding(top = 2.dp))
                                }
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus), shape = RoundedCornerShape(16.dp),
                    placeholder = { Text(if (asLink) "Paste a link" else if (kindPick == LogKind.NOTE) "A thought, a quote, anything" else "What needs doing?") }, maxLines = 5,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = TextTitle),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    colors = fieldColors()
                )
                Text("OPTIONAL DETAILS", fontSize = TextCaption, letterSpacing = 1.1.sp, color = Faint, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!asLink && kind != LogKind.NOTE) {
                        if (shownDue != null) AddChip(dayChip(shownDue, today), on = true) { picking = true }
                        else {
                            AddChip("Today", on = false) { due = today }
                            AddChip("Tomorrow", on = false) { due = today.plusDays(1) }
                        }
                        shownMinutes?.let { m -> AddChip(TaskRules.minutesLabel(m), on = true) { details = true } }
                    }
                    AddChip(if (details) "Fewer" else "More", on = false) { details = !details }
                }
                if (details) {
                    val tags: @Composable () -> Unit = { TagRow(tagData, (picked + typedTags).distinct(), compact = true, onToggle = ::toggleTag) }
                    when {
                        asLink || kind == LogKind.NOTE -> tags()
                        kind == LogKind.EVENT -> {
                            MiniSection("Date") { DateMini(shownDue ?: today, { due = it }, { picking = true }) }
                            MiniSection("Time · Length") {
                                MiniChip("All day", evTime == null) { evTime = null }
                                MiniChip(evTime?.format(HM) ?: "Pick time", evTime != null) {
                                    val t = evTime ?: LocalTime.of(9, 0)
                                    TimePickerDialog(ctx, { _, h, m -> evTime = LocalTime.of(h, m) }, t.hour, t.minute, true).show()
                                }
                                if (evTime != null) { MiniGap(); LengthMini(evMinutes, listOf(30, 60, 120, 240)) { evMinutes = it } }
                            }
                            PlaceRow(vault, evPlace, { evPlace = it }, title = "Location", hint = null, compact = true)
                            CompactField(evAddress, { evAddress = it }, "Or type an address")
                            Column(Modifier.padding(top = 8.dp)) {
                                MiniLabel("Notes")
                                CompactField(evNote, { evNote = it }, "Anything to remember")
                            }
                            SwitchLine("Add to Proton Calendar", "Sends you an invite. Tap Yes in Proton Mail.", evProton) { evProton = it; prefs.eventsToProton = it }
                            tags()
                        }
                        kind == LogKind.IDEA -> {
                            val projects = rememberProjects(vault, prefs)
                            MiniSection("Project") {
                                MiniChip("None", ideaProject == null) { ideaProject = null }
                                projects.forEach { p -> MiniChip(p, ideaProject == p) { ideaProject = if (ideaProject == p) null else p } }
                            }
                            MiniSection("Review by") { DateMini(due, { due = it }, { picking = true }, week = true, none = true) }
                            tags()
                        }
                        kind == LogKind.EXPLORE -> {
                            MiniSection("Look into · Length") {
                                DateMini(shownDue, { due = it }, { picking = true }, week = true)
                                MiniGap()
                                LengthMini(shownMinutes, listOf(15, 30, 60)) { minutes = it }
                            }
                            Column(Modifier.padding(top = 8.dp)) {
                                MiniLabel("Link")
                                CompactField(exploreLink, { exploreLink = it }, "A link to start from (optional)", uri = true)
                            }
                            tags()
                        }
                        else -> {
                            MiniSection("Date · Length") {
                                DateMini(shownDue, { due = it }, { picking = true })
                                MiniGap()
                                LengthMini(shownMinutes, listOf(15, 30, 60, 120)) { minutes = it }
                            }
                            PriorityMini(shownPriority) { priority = it }
                            RepeatMini(repeat) { repeat = it }
                            tags()
                            PlaceRow(vault, text, { text = it }, hint = null, compact = true)
                            SwitchLine("▤ Print now", "A ticket for this task comes out of the printer", printNow) { printNow = it; prefs.capturePrintNow = it }
                        }
                    }
                }
                problem?.let { Text(it, fontSize = TextSmall, color = Warn, modifier = Modifier.padding(top = 10.dp)) }
                if (waiting > 0) Text(
                    if (waiting == 1) "1 thing is waiting to save. It will be tried again on its own." else "$waiting things are waiting to save. They will be tried again on their own.",
                    fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 10.dp)
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(14.dp)).background(Bg).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Destination", fontSize = TextSmall, color = Muted, modifier = Modifier.weight(1f))
                Text(
                    when { asLink -> "Read later"; kindPick == LogKind.NOTE -> "Inbox note"; else -> "Tasks · Today's queue" },
                    fontSize = TextSmall, fontWeight = FontWeight.SemiBold, color = TextMain
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Cancel", color = TextMain, fontSize = TextBody, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Surface2).clickable { close() }.padding(vertical = 13.dp)
                )
                Text(
                    when { busy -> "Saving…"; asLink -> "Save link"; kindPick == LogKind.NOTE -> "Save note"; else -> "Save task" },
                    color = OnPrimary, fontSize = TextBody, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1.4f).clip(RoundedCornerShape(14.dp)).background(if (canAdd) Primary else Primary.copy(alpha = 0.4f))
                        .clickable(enabled = canAdd) { submit() }.padding(vertical = 13.dp)
                )
            }
        }
    }
    if (picking) PickDateDialog(shownDue, onPick = { due = it; picking = false }, onDismiss = { picking = false })
}

private const val DRAFT = "add"
private const val KEPT = "Couldn't save that. It's kept on the phone and will be tried again."

/**
 * Adds the task and returns it as it now stands in Quick Task (for Undo and Print), or null when it went into
 * someone's gift ideas instead. Call off the main thread.
 */
private fun addTask(ctx: Context, uri: Uri, value: String, line: String, due: LocalDate?): TaskItem? {
    // "gift idea for Mum: kneeler" goes in Mum's note when there is one (People, Stage 5).
    People.giftIdea(value)?.let { (who, idea) ->
        val v = appVault(ctx, uri)
        People.find(People.list(v), who)?.let { p -> People.addGift(v, p, idea); return null }
    }
    val w = VaultWriter(ctx, uri)
    w.addTask(line, due?.toString())
    val raw = TaskNote.newTask(line, due?.toString())
    return runCatching { w.listQuickTasks().lastOrNull { it.raw.trimEnd() == raw } }.getOrNull()
}

private fun placeholder(kind: LogKind, link: Boolean) = if (link) "Paste a link" else when (kind) {
    LogKind.EVENT -> "What's on?"
    LogKind.IDEA -> "What's the idea?"
    LogKind.EXPLORE -> "What do you want to look into?"
    LogKind.NOTE -> "A thought, a quote, anything"
    else -> "What needs doing? Try \"fri 15m\""
}

@Composable
private fun AddChip(label: String, on: Boolean, onClick: () -> Unit) {
    Text(
        label, fontSize = TextSmall, maxLines = 1, color = if (on) Primary else Muted, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier.clip(CircleShape).background(if (on) PrimaryTint else Color.Transparent)
            .border(1.dp, if (on) Primary else Outline, CircleShape).clickable(onClick = onClick).padding(horizontal = 13.dp, vertical = 8.dp)
    )
}

@Composable
private fun RoundTool(icon: String, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp).clip(CircleShape).border(1.dp, Outline, CircleShape).clickable(onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) { Text(icon, fontSize = TextTitle) }
}

@Composable
private fun SwitchLine(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, Outline, RoundedCornerShape(12.dp))
            .padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = TextBody)
            Text(sub, fontSize = TextCaption, color = Muted)
        }
        AppSwitch(on, onChange)
    }
}
