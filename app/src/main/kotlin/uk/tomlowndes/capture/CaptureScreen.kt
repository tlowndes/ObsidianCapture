package uk.tomlowndes.capture

import androidx.compose.material3.minimumInteractiveComponentSize
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Capture: Task, Read later, or Jarvis (talk or type). When Jarvis sorts a ramble into tasks, ideas or a tidied
 * note, it waits in [AppPrefs.jarvisFound] until Check and save. Nothing reaches the vault until Save.
 */
@Composable
fun CaptureScreen(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, onScan: () -> Unit = {}, onScanPage: () -> Unit = onScan, onPrintToday: () -> Unit = {}, onOpenSettings: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Always open on Add (a task). The last visit is not remembered. A share can ask for Tower once.
    var mode by remember { mutableIntStateOf(CapturePreset.mode?.coerceIn(0, 2) ?: 0) }
    LaunchedEffect(Unit) { CapturePreset.mode = null }
    var found by remember { mutableStateOf(prefs.jarvisFound) }
    var checking by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var waiting by remember { mutableIntStateOf(0) }
    fun refreshWaiting() { scope.launch { waiting = withContext(Dispatchers.IO) { PhoneOutbox.pendingCount(ctx) } } }
    LaunchedEffect(Unit) { refreshWaiting() }

    fun setFound(r: SortResult?) { found = r; prefs.jarvisFound = r }

    val pill: @Composable () -> Unit = {
        Column {
            // "Add" is where it goes. Task, event, idea and explore are the kind row under it, so Task is not picked twice.
            PillSwitch(listOf("Add", "Read later", prefs.assistantName), mode) { mode = it }
            if (waiting > 0) Text(
                if (waiting == 1) "1 thing waiting to save or send. It will be tried again on its own."
                else "$waiting things waiting to save or send. They will be tried again on their own.",
                fontSize = 12.5.sp, color = Muted, modifier = Modifier.padding(top = 8.dp)
            )
        }
    }

    val f = found
    if (checking && f != null) {
        BackHandler { checking = false }
        CheckAndSave(
            f, vault,
            onBack = { checking = false },
            onDiscard = { setFound(null); checking = false },
            onSave = { r ->
                val uri = vault ?: run { scope.launch { snack.showSnackbar("Pick your vault folder in Settings first") }; return@CheckAndSave }
                if (saving) return@CheckAndSave
                saving = true
                scope.launch {
                    withContext(Dispatchers.IO) { runCatching { Sorting.save(r, VaultWriter(ctx, uri), IdeaStore(ctx, uri, prefs)) } }
                        .onSuccess {
                            withContext(Dispatchers.IO) { Outbox(java.io.File(ctx.filesDir, "outbox.json")).succeed(Outbox.id(Outbox.SAVE_SORT, Sorting.toJson(r))) }
                            setFound(null); checking = false
                            snack.showSnackbar(
                                if (r.addTo != null) "Added to ${r.addTo?.title}" else if (r.noteTitle != null) "Saved · note in ${VaultWriter.INBOX}" else "Saved"
                            )
                        }
                        .onFailure {
                            PhoneOutbox.keepSort(ctx, r)
                            refreshWaiting()
                            snack.showSnackbar("Couldn't save that. It's kept on the phone and will be tried again.")
                        }
                    saving = false
                }
            }
        )
        return
    }

    if (mode == 2) {
        JarvisScreen(prefs, snack, onOpenSettings, title = "Capture", header = pill, found = found,
            // Tasks from several answers wait on one Check and save card until it's dealt with.
            onFound = { r -> setFound(found?.let { o -> if (r.note == null && o.note == null) o.copy(tasks = o.tasks + r.tasks, ideas = o.ideas + r.ideas) else null } ?: r) },
            onCheck = { checking = true }, onPrintToday = onPrintToday, onQueued = { refreshWaiting() })
        return
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Capture", fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, modifier = Modifier.weight(1f))
        }
        pill()
        Box(Modifier.height(14.dp))
        QuickAdd(vault, prefs, link = mode == 1, snack = snack, onQueued = { refreshWaiting() })
        // Snap and Scan as two labelled doors instead of a bare 📷 (fold-doors-v1).
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("📷 Snap anything" to onScan, "📓 Scan a page" to onScanPage).forEach { (label, go) ->
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(CircleShape).border(1.dp, Outline, CircleShape).clickable(onClick = go).padding(vertical = 11.dp))
            }
        }
        Box(Modifier.height(16.dp))
    }
}

@Composable
private fun CheckAndSave(result: SortResult, vault: Uri?, onBack: () -> Unit, onDiscard: () -> Unit, onSave: (SortResult) -> Unit) {
    var r by remember(result) { mutableStateOf(result) }
    var editing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Muted) }
            Text("Check and save", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        val title = r.noteTitle
        // The title a note had before it was switched to "Add to a note", for switching back.
        var lastTitle by remember { mutableStateOf(result.noteTitle) }
        LaunchedEffect(title) { if (title != null) lastTitle = title }
        r.note?.let { note ->
            GroupLabel("Note")
            SaveToSwitch(
                adding = r.addTo != null,
                onNew = { if (r.addTo != null) r = r.copy(addTo = null, noteTitle = lastTitle) },
                onAdd = { if (r.addTo == null) r = r.copy(addTo = NoteTarget(""), noteTitle = null) },
            )
            val target = r.addTo
            if (target != null) {
                AddToCard(r, target, note, vault, onChange = { r = it }, onRemove = { r = r.copy(note = null, addTo = null) })
            } else if (title != null) {
                NoteCard(title, note, onEdit = { editing = true }, onRemove = { r = r.copy(note = null, noteTitle = null) })
                NoteTagChips(r.noteTags) { r = r.copy(noteTags = it) }
            } else {
                ListCard(Modifier.padding(top = 6.dp)) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(note, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                        Text("✕", color = Muted, fontSize = 14.sp, modifier = Modifier.minimumInteractiveComponentSize().clickable { r = r.copy(note = null) }.padding(start = 10.dp))
                    }
                }
            }
        }
        if (editing && title != null) EditNoteDialog(title, r.note.orEmpty(), onDismiss = { editing = false }) { t, md ->
            val body = md.trim().ifEmpty { null }
            r = r.copy(note = body, noteTitle = if (body == null) null else Sorting.safeTitle(t) ?: title)
            editing = false
        }
        if (r.tasks.isNotEmpty()) {
            GroupLabel("Tasks · ${r.tasks.size}")
            ListCard(Modifier.padding(top = 6.dp)) {
                r.tasks.forEachIndexed { i, t ->
                    if (i > 0) HorizontalDivider(color = Outline)
                    SortedRow(
                        work = t.tag in TaskViews.WORK_TAGS, text = t.text, tag = t.tag,
                        trailing = t.due?.let { d -> dueChip(d) },
                        onRemove = { r = r.copy(tasks = r.tasks - t) }
                    )
                }
            }
        }
        if (r.ideas.isNotEmpty()) {
            GroupLabel("Project idea · ${r.ideas.size}")
            ListCard(Modifier.padding(top = 6.dp)) {
                r.ideas.forEachIndexed { i, idea ->
                    if (i > 0) HorizontalDivider(color = Outline)
                    SortedRow(work = false, text = idea, tag = null, trailing = "idea", onRemove = { r = r.copy(ideas = r.ideas - idea) })
                }
            }
        }
        if (r.isEmpty) Text("Nothing left to save", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 12.dp))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Discard", color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clip(CircleShape).border(1.dp, Outline, CircleShape).clickable(onClick = onDiscard).padding(vertical = 13.dp))
            // An addition waits until a real note is picked.
            val ready = !r.isEmpty && (r.addTo == null || r.addTo?.path != null)
            Text("Save", color = OnPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clip(CircleShape).background(if (ready) Primary else Primary.copy(alpha = 0.4f))
                    .clickable(enabled = ready) { onSave(r) }.padding(vertical = 13.dp))
        }
    }
}

/** Tower notes: New note / Add to a note. */
@Composable
private fun SaveToSwitch(adding: Boolean, onNew: () -> Unit, onAdd: () -> Unit) {
    Row(
        Modifier.padding(top = 6.dp).fillMaxWidth().clip(CircleShape).background(Surface1).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        listOf("📄 New note" to !adding, "➕ Add to a note" to adding).forEachIndexed { i, (label, on) ->
            Text(
                label, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, color = if (on) TextMain else Muted,
                modifier = Modifier.weight(1f).clip(CircleShape).background(if (on) Surface2 else Color.Transparent)
                    .border(1.dp, if (on) Primary else Color.Transparent, CircleShape)
                    .clickable { if (i == 0) onNew() else onAdd() }.padding(vertical = 9.dp)
            )
        }
    }
}

/** Work / Personal on a new note, written as `tags:` in its properties. */
@Composable
private fun NoteTagChips(tags: List<String>, onChange: (List<String>) -> Unit) {
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Tags", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(end = 4.dp))
        listOf("work", "personal").forEach { t ->
            val on = t in tags
            Text(
                t.replaceFirstChar { it.uppercase() }, fontSize = 13.sp, color = if (on) Primary else Muted,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (on) PrimaryTint else Color.Transparent)
                    .border(1.dp, if (on) Primary else Outline, RoundedCornerShape(12.dp))
                    .clickable { onChange(if (on) tags - t else tags + t) }.padding(horizontal = 11.dp, vertical = 6.dp)
            )
        }
    }
}

/** Add to a note: which note, which heading, and the line that will be added. Nothing is written until Save. */
@Composable
private fun AddToCard(r: SortResult, target: NoteTarget, note: String, vault: Uri?, onChange: (SortResult) -> Unit, onRemove: () -> Unit) {
    val ctx = LocalContext.current
    var all by remember { mutableStateOf<List<NoteInfo>>(emptyList()) }
    var picking by remember { mutableStateOf(false) }
    var heads by remember { mutableStateOf<List<String>?>(null) }
    var defaulted by remember(target.path) { mutableStateOf(false) }
    LaunchedEffect(vault) {
        val uri = vault ?: return@LaunchedEffect
        all = withContext(Dispatchers.IO) { runCatching { NoteIndex.paths(appVault(ctx, uri)) }.getOrDefault(emptyList()) }
    }
    // The name as said becomes a real note as soon as the list is in; when nothing fits, Save stays off until one is picked.
    LaunchedEffect(all, target.path, target.title) {
        if (target.path == null && all.isNotEmpty())
            NoteAppend.find(all, target.title)?.let { onChange(r.copy(addTo = target.copy(title = it.title, path = it.path))) }
    }
    LaunchedEffect(target.path) {
        heads = null
        val uri = vault ?: return@LaunchedEffect
        val p = target.path ?: return@LaunchedEffect
        val hs = withContext(Dispatchers.IO) { runCatching { NoteAppend.headings(NoteText.lines(VaultIo.read(appVault(ctx, uri), p))) }.getOrDefault(emptyList()) }
        heads = hs
        // A project note's Log is where a dated line belongs; anything else defaults to the end.
        if (!defaulted && target.heading == null) {
            defaulted = true
            hs.firstOrNull { it.trimStart('#').trim().equals("log", ignoreCase = true) }
                ?.let { onChange(r.copy(addTo = target.copy(heading = it.trimStart('#').trim()))) }
        }
    }
    Column(
        Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1)
            .border(1.dp, Outline, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (target.path != null) target.title else if (target.title.isBlank()) "Pick a note" else "No note called “${target.title}”",
                fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (target.path != null) TextMain else Amber, modifier = Modifier.weight(1f))
            Text("Change", fontSize = 12.5.sp, color = Primary, modifier = Modifier.clickable { picking = true }.padding(start = 10.dp))
            Text("✕", color = Muted, fontSize = 14.sp, modifier = Modifier.minimumInteractiveComponentSize().clickable(onClick = onRemove).padding(start = 12.dp))
        }
        target.path?.let { Text(it, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted, modifier = Modifier.padding(top = 2.dp)) }
        val hs = heads
        if (target.path != null && hs != null) {
            Text("UNDER", fontSize = 12.sp, letterSpacing = 1.sp, fontFamily = FontFamily.Monospace, color = Muted, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                hs.forEach { h ->
                    val name = h.trimStart('#').trim()
                    val on = target.heading.equals(name, ignoreCase = true)
                    HeadChip(h, on) { onChange(r.copy(addTo = target.copy(heading = name))) }
                }
                HeadChip("End of note", target.heading == null) { onChange(r.copy(addTo = target.copy(heading = null))) }
            }
        }
        Text("PREVIEW", fontSize = 12.sp, letterSpacing = 1.sp, fontFamily = FontFamily.Monospace, color = Muted, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Bg).padding(12.dp)) {
            target.heading?.let { Text("## $it", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted) }
            NoteAppend.entry(note, LocalDate.now()).forEach { Text(it, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Green) }
        }
    }
    if (picking) PickNoteDialog(all, onDismiss = { picking = false }) { n ->
        picking = false
        onChange(r.copy(addTo = NoteTarget(n.title, n.path, null)))
    }
}

@Composable
private fun HeadChip(label: String, on: Boolean, onClick: () -> Unit) {
    Text(
        label, fontSize = 13.sp, maxLines = 1, color = if (on) Primary else Muted,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (on) PrimaryTint else Color.Transparent)
            .border(1.dp, if (on) Primary else Outline, RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 6.dp)
    )
}

/** Search the vault's notes by name; with nothing typed, the ones changed most recently. */
@Composable
internal fun PickNoteDialog(all: List<NoteInfo>, onDismiss: () -> Unit, onPick: (NoteInfo) -> Unit) {
    var q by remember { mutableStateOf("") }
    val shown = remember(all, q) {
        if (q.isBlank()) VaultBrowse.recent(all, 8)
        else VaultSearch.search(all, q, mode = VaultSearch.Mode.TITLES, limit = 30).map { it.note }
    }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Surface1,
        title = { Text("Pick a note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(q, { q = it }, singleLine = true, label = { Text("Search") }, colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    if (shown.isEmpty()) Text("No notes found", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 10.dp))
                    shown.forEach { n ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(n) }.padding(vertical = 8.dp)) {
                            Text(n.title, fontSize = 14.sp)
                            Text(n.folder, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted) } }
    )
}

/** A tidied note from a ramble: title, the start of the note, where it will be saved, and Edit. */
@Composable
private fun NoteCard(title: String, markdown: String, onEdit: () -> Unit, onRemove: () -> Unit) {
    var all by remember { mutableStateOf(false) }
    val lines = markdown.lines()
    val long = lines.size > 12
    Column(
        Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1)
            .border(1.dp, Outline, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("✕", color = Muted, fontSize = 14.sp, modifier = Modifier.minimumInteractiveComponentSize().clickable(onClick = onRemove).padding(start = 10.dp))
        }
        (if (long && !all) lines.take(12) else lines).forEach { l ->
            val t = l.trimEnd()
            when {
                t.isBlank() -> Box(Modifier.height(4.dp))
                t.startsWith("#") -> Text(t.trimStart('#').trim(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                t.trimStart().startsWith("- ") || t.trimStart().startsWith("* ") ->
                    Text("• " + t.trimStart().drop(2), fontSize = 12.5.sp, color = Muted, lineHeight = 18.sp, modifier = Modifier.padding(start = 6.dp))
                else -> Text(t, fontSize = 12.5.sp, color = Muted, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (long) Text(if (all) "Show less" else "Show all", fontSize = 12.5.sp, color = Primary,
            modifier = Modifier.clickable { all = !all }.padding(top = 6.dp))
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("→ ${VaultWriter.INBOX}/$title.md", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Primary,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("Edit ✎", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Primary,
                modifier = Modifier.clickable(onClick = onEdit).padding(start = 10.dp))
        }
        Text("Your own words are kept, folded at the bottom of the note.", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun EditNoteDialog(title: String, markdown: String, onDismiss: () -> Unit, onDone: (String, String) -> Unit) {
    var t by remember { mutableStateOf(title) }
    var md by remember { mutableStateOf(markdown) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Surface1,
        title = { Text("Edit note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(t, { t = it }, singleLine = true, label = { Text("Title") }, colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(md, { md = it }, minLines = 8, maxLines = 16, colors = fieldColors(), modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = { onDone(t, md) }, enabled = t.isNotBlank()) { Text("Done", color = Primary) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted) } }
    )
}

private fun dueChip(d: LocalDate): String {
    val today = LocalDate.now()
    return when (d) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> d.format(DateTimeFormatter.ofPattern("EEE d", Locale.UK))
    }
}

@Composable
private fun SortedRow(work: Boolean, text: String, tag: String?, trailing: String?, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).fillMaxHeight().clip(RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp)).background(if (work) WorkEdge else PersonalEdge))
        Row(Modifier.weight(1f).padding(start = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, fontSize = 13.5.sp, modifier = Modifier.weight(1f, fill = false))
            tag?.let { Text(" $it", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = if (it == "#bill") Amber else Purple) }
        }
        trailing?.let {
            Text(it, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted,
                modifier = Modifier.clip(CircleShape).border(1.dp, Outline, CircleShape).padding(horizontal = 7.dp, vertical = 2.dp))
        }
        Text("✕", color = Muted, fontSize = 14.sp, modifier = Modifier.minimumInteractiveComponentSize().clickable(onClick = onRemove).padding(start = 10.dp))
    }
}

private data class Added(val isLink: Boolean, val text: String, val sub: String)

private enum class CaptureSheet { KIND, DATE, TIME, REPEAT, TAGS, PLACE }

/** A small chip along the bottom of the capture box; [on] when it holds a value. */
@Composable
private fun ToolChip(label: String, on: Boolean, onClick: () -> Unit) {
    Text(
        label, fontSize = 12.5.sp, maxLines = 1, color = if (on) Primary else Muted,
        modifier = Modifier.clip(CircleShape).background(if (on) PrimaryTint else Color.Transparent)
            .border(1.dp, if (on) Primary else Outline, CircleShape).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

/** Task and Read later, as Capture had them before Flight Deck: one field, due chips for tasks, Just added. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun QuickAdd(vault: Uri?, prefs: AppPrefs, link: Boolean, snack: SnackbarHostState, onQueued: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val history = remember { mutableStateListOf<Added>() }
    var text by remember(link) { mutableStateOf("") }
    var due by remember { mutableStateOf<LocalDate?>(null) }
    var printNow by remember { mutableStateOf(prefs.capturePrintNow) }
    // "＋ Add on this day" from Month view: start with that date picked.
    LaunchedEffect(CapturePreset.date) { CapturePreset.date?.let { due = it; CapturePreset.date = null } }
    var minutes by remember { mutableStateOf<Int?>(null) }
    var repeat by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<CaptureSheet?>(null) }
    var busy by remember { mutableStateOf(false) }
    // Tags picked on the Tag row; ones typed as #word in the box count too.
    var picked by remember { mutableStateOf<List<String>>(emptyList()) }
    // Rapid log (paper-hybrid-v1): the kind chip, overridden by a mark typed at the start of the line.
    var kindPick by remember { mutableStateOf(LogKind.TASK) }
    var priority by remember { mutableStateOf(Priority.NONE) }
    // Event details (capture-compact-v3).
    var evTime by remember { mutableStateOf<java.time.LocalTime?>(null) }
    var evMinutes by remember { mutableStateOf<Int?>(60) }
    var evPlace by remember { mutableStateOf("") }
    var evAddress by remember { mutableStateOf("") }
    var evNote by remember { mutableStateOf("") }
    // Idea: the project it belongs to. Explore: a link to start from.
    var ideaProject by remember { mutableStateOf<String?>(null) }
    var exploreLink by remember { mutableStateOf("") }
    val today0 = LocalDate.now()
    val entry = if (link) null else RapidLog.parse(text, today0, kindPick)
    val kind = entry?.kind ?: LogKind.TASK
    // ★ typed or scanned is a task with High priority; the page shows it as a task.
    val shown = if (kind == LogKind.PRIORITY) LogKind.TASK else kind
    val tagData = rememberTagData(vault)
    val places = rememberPlaces(vault).first
    // A link is saved as typed, so only the chips tag it.
    val typedTags = if (link) emptyList() else Tags.inText(text)
    val onTags = (picked + typedTags).distinct()

    fun toggleTag(tag: String) {
        when {
            tag in typedTags -> text = Tags.remove(text, tag)
            tag in picked -> picked = picked - tag
            else -> picked = picked + tag
        }
    }

    fun done(text0: String, sub: String, msg: String) {
        history.add(0, Added(false, text0, sub))
        text = ""; picked = emptyList(); kindPick = LogKind.TASK; due = null
        evTime = null; evMinutes = 60; evPlace = ""; evAddress = ""; evNote = ""
        scope.launch { snack.showSnackbar(msg) }
    }

    var evProton by remember { mutableStateOf(prefs.eventsToProton) }
    fun saveEvent(e: AppEvent) {
        val uri = vault ?: run { scope.launch { snack.showSnackbar("Pick your vault folder in Settings first") }; return }
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching {
                val v = appVault(ctx, uri)
                AppEvents.add(v, e)
                // Add to Proton Calendar (events-to-proton-v1): the box emails an invite, Tom taps Yes.
                if (evProton) InboxSort.askCalendar(v, AppEvents.ask(e))
                runCatching { CalendarSync.refreshApp(ctx, uri) }
            } }
            busy = false
            r.onSuccess {
                val whenText = dueLabel(e.date) + (e.time?.let { " " + it.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")) } ?: " · all day")
                done(e.title, "○ Event · $whenText" + (e.place?.let { " · 📍 $it" } ?: "") + (if (evProton) " · invite to Proton" else ""),
                    if (evProton) "Event added · Proton invite on its way" else "Event added")
            }.onFailure { snack.showSnackbar("Couldn't save the event: ${it.message ?: "try again"}") }
        }
    }

    /** A – note line (typed or kept from before): one line at the end of Inbox.md. */
    fun saveLog(value: String) {
        val uri = vault ?: run { scope.launch { snack.showSnackbar("Pick your vault folder in Settings first") }; return }
        busy = true
        val line = "- " + Tags.withTags(value, picked).replace("\n", " ")
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).appendInbox(listOf(line)) } }
            busy = false
            r.onSuccess { done(value, "– Note · ${VaultWriter.INBOX}/Inbox", "Note logged") }.onFailure {
                PhoneOutbox.keepLines(ctx, listOf(line)); onQueued(); text = ""
                snack.showSnackbar("Couldn't save that. It's kept on the phone and will be tried again.")
            }
        }
    }

    fun submit() {
        if (busy) return
        if (entry != null && entry.kind == LogKind.EVENT) {
            if (entry.text.isBlank()) return
            val tag = Errands.tags(evPlace).firstOrNull()
            val place = evAddress.trim().ifEmpty { null } ?: tag?.let { t -> places.firstOrNull { it.tag == t }?.label ?: t }
            saveEvent(AppEvent(due ?: entry.due ?: LocalDate.now(), Tags.withTags(entry.text, picked).trim(), evTime,
                if (evTime != null) evMinutes else null, place, evNote.trim().ifEmpty { null }))
            return
        }
        if (entry != null && entry.kind == LogKind.NOTE) { if (entry.text.isNotBlank()) saveLog(entry.text); return }
        // Typed date and estimate fill in what the chips left empty; the mark and those words come off the task.
        val wasKind = entry?.kind ?: LogKind.TASK
        // Ideas and explores are tasks with their tag, so they show in the task list (capture-compact-v3).
        val value = (entry?.text ?: text).trim().let { v ->
            if (link || v.isEmpty()) v else RapidLog.withKindTag(v, wasKind) +
                (if (wasKind == LogKind.IDEA) ideaProject?.let { " [[$it]]" } ?: "" else "") +
                (if (wasKind == LogKind.EXPLORE) exploreLink.trim().takeIf { it.isNotEmpty() }?.let { " $it" } ?: "" else "")
        }
        val uri = vault
        if (value.isEmpty() || busy) return
        if (uri == null) { scope.launch { snack.showSnackbar("Pick your vault folder in Settings first") }; return }
        busy = true
        val wasRule = repeat
        // A repeating task needs a first date for the series to count from.
        val wasDue = due ?: entry?.due ?: if (wasRule != null) LocalDate.now() else null
        val wasMin = minutes ?: entry?.minutes
        val star = ""
        val wantPrint = printNow && wasKind == LogKind.TASK && !link
        var toPrint: TaskItem? = null
        val wasTags = picked.filter { it !in typedTags }
        val wasTyped = typedTags
        val wasPriority = if (priority == Priority.NONE && wasKind == LogKind.PRIORITY) Priority.HIGH else priority
        fun taskLine() = (Tags.withTags(value, wasTags) + (wasMin?.let { " ⏱ ${it}m" } ?: "") + star + (wasRule?.let { " 🔁 $it" } ?: ""))
            .let { if (wasPriority != Priority.NONE) Priority.with(it, wasPriority) else it }
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    if (link) {
                        val url = if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(value)) value else "https://$value"
                        ReadLater.save(ctx, uri, url, null, wasTags)
                    } else {
                        // "gift idea for Mum: kneeler" goes in Mum's note when there is one (People, Stage 5).
                        val gift = People.giftIdea(value)?.let { (who, idea) ->
                            val v = appVault(ctx, uri)
                            People.find(People.list(v), who)?.also { p -> People.addGift(v, p, idea) }
                        }
                        if (gift == null) {
                            val w = VaultWriter(ctx, uri)
                            w.addTask(taskLine(), wasDue?.toString())
                            // Print now: find the line just added so its ticket can print.
                            if (wantPrint) toPrint = runCatching { w.listQuickTasks().lastOrNull { it.raw.trimEnd() == TaskNote.newTask(taskLine(), wasDue?.toString()) } }.getOrNull()
                        }
                        true
                    }
                }
            }
            busy = false
            r.onSuccess { full ->
                val tagNote = (wasTags + wasTyped).distinct().joinToString("") { " · ${Tags.label(it)}" }
                history.add(0, Added(link, if (link) value else Tags.strip(value).ifBlank { value },
                    (if (link) (if (full) "Read later · full page" else "Read later · link only")
                    else (when (wasKind) { LogKind.IDEA -> "! Idea"; LogKind.EXPLORE -> "? Explore"; else -> "Task" }) + (wasDue?.let { " · due ${dueLabel(it)}" } ?: "") + (wasMin?.let { " · ${TaskRules.minutesLabel(it)}" } ?: "") +
                        (wasRule?.let { " · ↻ $it" } ?: "") + (if (wasPriority != Priority.NONE) " · ${wasPriority.mark}" else "")) + tagNote))
                text = ""; due = null; minutes = null; repeat = null; picked = emptyList(); kindPick = LogKind.TASK; priority = Priority.NONE
                ideaProject = null; exploreLink = ""
                val pt = toPrint
                if (pt != null) scope.launch {
                    val pr = runCatching { TicketPrint.print(ctx, uri, listOf(pt)) }
                    snack.showSnackbar(pr.fold({ TicketMarks.warning ?: "Task added and printed. It's on the rail" }, { "Task added. Couldn't print: ${it.message}" }))
                } else if (wantPrint) snack.showSnackbar("Task added. Couldn't find it to print, use ▤ on its row")
                else snack.showSnackbar(if (!link) (when (wasKind) { LogKind.IDEA -> "Idea added"; LogKind.EXPLORE -> "Added to explore"; else -> "Task added" }) else if (full) "Saved page to Read It Later" else "Saved link only (couldn't fetch the page)")
            }.onFailure {
                if (link) {
                    val url = if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(value)) value else "https://$value"
                    PhoneOutbox.keepLink(ctx, url, wasTags)
                } else {
                    PhoneOutbox.keepTask(ctx, taskLine(), wasDue?.toString())
                }
                onQueued()
                snack.showSnackbar("Couldn't save that. It's kept on the phone and will be tried again.")
            }
        }
    }

    val canSend = text.isNotBlank() && !busy
    // capture-compact-v3: one page for task, event, idea and explore; the rows under the box change with the kind.
    if (!link) {
        KindRow(shown) { k -> text = RapidLog.mark(text).second; kindPick = k }
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
            placeholder = { Text(when (shown) {
                LogKind.EVENT -> "What's on?"
                LogKind.IDEA -> "What's the idea?"
                LogKind.EXPLORE -> "What do you want to look into?"
                LogKind.NOTE -> "A thought, a quote, anything"
                else -> "What needs doing? Try \"fri 15m\""
            }) }, minLines = 2,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            colors = fieldColors()
        )
        if (entry != null && text.isNotBlank() && (entry.due != null && due == null || entry.minutes != null && minutes == null)) {
            val bits = listOfNotNull(
                entry.due?.takeIf { due == null }?.let { dueChip(it) },
                entry.minutes?.takeIf { minutes == null }?.let { TaskRules.minutesLabel(it) },
            )
            Text("→ " + bits.joinToString(" · "), fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Green,
                modifier = Modifier.padding(top = 4.dp, start = 4.dp))
        }
        val shownDue = due ?: entry?.due
        when (shown) {
            LogKind.EVENT -> {
                MiniSection("Date") { DateMini(due ?: entry?.due ?: LocalDate.now(), { due = it }, { picking = true }) }
                MiniSection("Time · Length") {
                    MiniChip("All day", evTime == null) { evTime = null }
                    MiniChip(evTime?.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")) ?: "Pick time", evTime != null) {
                        val t = evTime ?: java.time.LocalTime.of(9, 0)
                        android.app.TimePickerDialog(ctx, { _, h, m -> evTime = java.time.LocalTime.of(h, m) }, t.hour, t.minute, true).show()
                    }
                    if (evTime != null) { MiniGap(); LengthMini(evMinutes, listOf(30, 60, 120, 240)) { evMinutes = it } }
                }
                PlaceRow(vault, evPlace, { evPlace = it }, title = "Location", hint = null, compact = true)
                CompactField(evAddress, { evAddress = it }, "Or type an address")
                Column(Modifier.padding(top = 8.dp)) {
                    MiniLabel("Notes")
                    CompactField(evNote, { evNote = it }, "Anything to remember")
                }
                Row(
                    Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Surface1)
                        .border(1.dp, Outline, RoundedCornerShape(12.dp)).padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Add to Proton Calendar", fontSize = 14.sp)
                        Text("Sends you an invite. Tap Yes in Proton Mail.", fontSize = 12.sp, color = Muted)
                    }
                    AppSwitch(evProton) { evProton = it; prefs.eventsToProton = it }
                }
                TagRow(tagData, onTags, compact = true, onToggle = ::toggleTag)
            }
            LogKind.IDEA -> {
                val projects = rememberProjects(vault, prefs)
                MiniSection("Project") {
                    MiniChip("None", ideaProject == null) { ideaProject = null }
                    projects.forEach { p -> MiniChip(p, ideaProject == p) { ideaProject = if (ideaProject == p) null else p } }
                }
                MiniSection("Review by") { DateMini(due, { due = it }, { picking = true }, week = true, none = true) }
                TagRow(tagData, onTags, compact = true, onToggle = ::toggleTag)
            }
            LogKind.EXPLORE -> {
                MiniSection("Look into · Length") {
                    DateMini(shownDue, { due = it }, { picking = true }, week = true)
                    MiniGap()
                    LengthMini(minutes ?: entry?.minutes, listOf(15, 30, 60)) { minutes = it }
                }
                Column(Modifier.padding(top = 8.dp)) {
                    MiniLabel("Link")
                    CompactField(exploreLink, { exploreLink = it }, "A link to start from (optional)", uri = true)
                }
                TagRow(tagData, onTags, compact = true, onToggle = ::toggleTag)
            }
            LogKind.NOTE -> TagRow(tagData, onTags, compact = true, onToggle = ::toggleTag)
            else -> {
                MiniSection("Date · Length") {
                    DateMini(shownDue, { due = it }, { picking = true })
                    MiniGap()
                    LengthMini(minutes ?: entry?.minutes, listOf(15, 30, 60, 120)) { minutes = it }
                }
                PriorityMini(if (priority == Priority.NONE && kind == LogKind.PRIORITY) Priority.HIGH else priority) { priority = it }
                RepeatMini(repeat) { repeat = it }
                TagRow(tagData, onTags, compact = true, onToggle = ::toggleTag)
                PlaceRow(vault, text, { text = it }, hint = null, compact = true)
                Row(
                    Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Surface1)
                        .border(1.dp, Outline, RoundedCornerShape(12.dp)).padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("▤ Print now", fontSize = 14.sp)
                        Text("A ticket for this task comes out of the printer", fontSize = 12.sp, color = Muted)
                    }
                    AppSwitch(printNow) { printNow = it; prefs.capturePrintNow = it }
                }
            }
        }
        Text(
            when (shown) { LogKind.EVENT -> "Add event"; LogKind.IDEA -> "Add idea"; LogKind.EXPLORE -> "Add explore"; LogKind.NOTE -> "Log note"; else -> "Add task" },
            color = OnPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp).fillMaxWidth().clip(CircleShape)
                .background(if (canSend) Primary else Primary.copy(alpha = 0.4f))
                .clickable(enabled = canSend) { submit() }.padding(vertical = 12.dp)
        )
    } else {
    // Read later: the text box is the hero (tidy-v1), with tags as a chip along its bottom edge.
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Surface1)
            .border(1.5.dp, if (text.isNotBlank()) Primary else Outline, RoundedCornerShape(20.dp))
            .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 10.dp)
    ) {
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(if (link) "Paste a link" else when (kind) {
                LogKind.NOTE -> "A thought, a quote, anything"
                LogKind.EVENT -> "What happened, or what's on"
                else -> "What needs doing? Try \"fri 15m\""
            }) },
            minLines = if (link) 1 else 3,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp),
            keyboardOptions = if (link) KeyboardOptions(keyboardType = KeyboardType.Uri) else KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent, cursorColor = Primary
            )
        )
        HorizontalDivider(color = Outline, modifier = Modifier.padding(start = 10.dp, bottom = 10.dp))
        Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!link) ToolChip("${kind.mark} ${kind.label.replaceFirstChar { it.uppercase() }}", kind != LogKind.TASK) { sheet = CaptureSheet.KIND }
                if (!link && kind.isTask) {
                    ToolChip(due?.let { dueLabel(it) } ?: "Date", due != null) { sheet = CaptureSheet.DATE }
                    ToolChip(minutes?.let { "⏱ " + TaskRules.minutesLabel(it) } ?: "⏱", minutes != null) { sheet = CaptureSheet.TIME }
                    ToolChip(if (repeat != null) "↻ on" else "↻", repeat != null) { sheet = CaptureSheet.REPEAT }
                }
                ToolChip(if (onTags.isEmpty()) "#" else onTags.joinToString(" ") { Tags.label(it) }, onTags.isNotEmpty()) { sheet = CaptureSheet.TAGS }
                if (!link && kind.isTask) ToolChip(placeChipLabel(text, places), Errands.tags(text).isNotEmpty()) { sheet = CaptureSheet.PLACE }
            }
            Box(
                Modifier.padding(start = 8.dp).size(38.dp).clip(CircleShape).background(if (canSend) Primary else Primary.copy(alpha = 0.35f))
                    .clickable(enabled = canSend) { submit() },
                contentAlignment = Alignment.Center
            ) { Text("↑", color = OnPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp) }
        }
    }
    }
    if (sheet != null) ModalBottomSheet(onDismissRequest = { sheet = null }, containerColor = Bg) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 28.dp)) {
            when (sheet) {
                CaptureSheet.KIND -> KindChips(kind) { kindPick = it; sheet = null }
                CaptureSheet.DATE -> {
                    val today = LocalDate.now()
                    val custom = due != null && due != today && due != today.plusDays(1)
                    Text("Due", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppChip(due == today, { due = if (due == today) null else today; sheet = null }, { Text("Today") })
                        AppChip(due == today.plusDays(1), { due = if (due == today.plusDays(1)) null else today.plusDays(1); sheet = null }, { Text("Tomorrow") })
                        AppChip(custom, { picking = true; sheet = null }, { Text(if (custom) dueLabel(due!!) else "Pick date") })
                    }
                }
                CaptureSheet.TIME -> {
                    Text("How long?", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ESTIMATES.forEach { m -> AppChip(minutes == m, { minutes = if (minutes == m) null else m; sheet = null }, { Text(TaskRules.minutesLabel(m)) }) }
                    }
                }
                CaptureSheet.REPEAT -> RepeatPicker(repeat, due, inlineCustom = true) { repeat = it }
                CaptureSheet.TAGS -> TagRow(tagData, onTags, onToggle = ::toggleTag)
                CaptureSheet.PLACE -> {
                    Text("Place", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    PlaceRow(vault, text, { text = it }, label = false)
                }
                null -> {}
            }
        }
    }
    if (history.isNotEmpty()) {
        // Folded by default on the task page so the form fits without scrolling (capture-compact-v3).
        var open by remember { mutableStateOf(link) }
        Box(Modifier.height(14.dp))
        Text("JUST ADDED · ${history.size} " + if (open) "▴" else "▾", fontSize = 12.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp,
            color = Muted, modifier = Modifier.clickable { open = !open }.padding(vertical = 4.dp))
        if (open) Column(Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1).border(1.dp, Outline, RoundedCornerShape(16.dp))) {
            history.take(5).forEachIndexed { i, e ->
                if (i > 0) HorizontalDivider(color = Outline)
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(if (e.isLink) LinkTint else TaskTint), contentAlignment = Alignment.Center) {
                        Text(if (e.isLink) "🔗" else listOf("–", "○", "!", "?").firstOrNull { e.sub.startsWith(it) } ?: "✓")
                    }
                    Column {
                        Text(e.text, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                        Text(e.sub, fontSize = 12.sp, color = Muted)
                    }
                }
            }
        }
    }
    if (picking) PickDateDialog(due, onPick = { due = it; picking = false }, onDismiss = { picking = false })
}

/** • task ○ event – note ★ priority: the rapid-log kind for the line in the box. */
@Composable
private fun KindChips(kind: LogKind, onPick: (LogKind) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LogKind.values().forEach { k ->
            val on = k == kind
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (on) PrimaryTint else Surface1)
                    .border(1.dp, if (on) Primary else Outline, RoundedCornerShape(12.dp)).clickable { onPick(k) }.padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(k.mark, fontSize = 17.sp, color = if (on) Primary else when (k) { LogKind.PRIORITY -> Amber; LogKind.EVENT -> Teal; else -> TextMain })
                Text(k.label, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted)
            }
        }
    }
}
