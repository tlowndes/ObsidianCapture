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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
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
 * Tower (talk or type), opened from 🎙 on the ＋ sheet or by sharing text to the app. When it sorts a ramble into
 * tasks, ideas or a tidied note, that waits in [AppPrefs.jarvisFound] until Check and save. Nothing reaches the vault
 * until Save. Adding a task, event, idea or link by hand is [AddSheet].
 */
@Composable
fun CaptureScreen(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, onPrintToday: () -> Unit = {}, onOpenSettings: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf(prefs.jarvisFound) }
    var checking by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var waiting by remember { mutableIntStateOf(0) }
    fun refreshWaiting() { scope.launch { waiting = withContext(Dispatchers.IO) { PhoneOutbox.pendingCount(ctx) } } }
    LaunchedEffect(Unit) { refreshWaiting() }

    fun setFound(r: SortResult?) { found = r; prefs.jarvisFound = r }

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

    JarvisScreen(prefs, snack, onOpenSettings, header = {
        if (waiting > 0) Text(
            if (waiting == 1) "1 thing waiting to save or send. It will be tried again on its own."
            else "$waiting things waiting to save or send. They will be tried again on their own.",
            fontSize = TextCaption, color = Muted
        )
    }, found = found,
        // Tasks from several answers wait on one Check and save card until it's dealt with.
        onFound = { r -> setFound(found?.let { o -> if (r.note == null && o.note == null) o.copy(tasks = o.tasks + r.tasks, ideas = o.ideas + r.ideas) else null } ?: r) },
        onCheck = { checking = true }, onPrintToday = onPrintToday, onQueued = { refreshWaiting() })
}

@Composable
private fun CheckAndSave(result: SortResult, vault: Uri?, onBack: () -> Unit, onDiscard: () -> Unit, onSave: (SortResult) -> Unit) {
    var r by remember(result) { mutableStateOf(result) }
    var editing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Muted) }
            Text("Check and save", fontSize = TextTitle, fontWeight = FontWeight.Bold)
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
                        Text(note, fontSize = TextSmall, modifier = Modifier.weight(1f))
                        Text("✕", color = Muted, fontSize = TextBody, modifier = Modifier.minimumInteractiveComponentSize().clickable { r = r.copy(note = null) }.padding(start = 10.dp))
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
        if (r.isEmpty) Text("Nothing left to save", color = Muted, fontSize = TextSmall, modifier = Modifier.padding(vertical = 12.dp))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Discard", color = Muted, fontSize = TextBody, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clip(CircleShape).border(1.dp, Outline, CircleShape).clickable(onClick = onDiscard).padding(vertical = 13.dp))
            // An addition waits until a real note is picked.
            val ready = !r.isEmpty && (r.addTo == null || r.addTo?.path != null)
            Text("Save", color = OnPrimary, fontSize = TextBody, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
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
                label, fontSize = TextSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, color = if (on) TextMain else Muted,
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
        Text("Tags", fontSize = TextCaption, color = Muted, modifier = Modifier.padding(end = 4.dp))
        listOf("work", "personal").forEach { t ->
            val on = t in tags
            Text(
                t.replaceFirstChar { it.uppercase() }, fontSize = TextSmall, color = if (on) Primary else Muted,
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
                fontSize = TextBody, fontWeight = FontWeight.Bold, color = if (target.path != null) TextMain else Amber, modifier = Modifier.weight(1f))
            Text("Change", fontSize = TextCaption, color = Primary, modifier = Modifier.clickable { picking = true }.padding(start = 10.dp))
            Text("✕", color = Muted, fontSize = TextBody, modifier = Modifier.minimumInteractiveComponentSize().clickable(onClick = onRemove).padding(start = 12.dp))
        }
        target.path?.let { Text(it, fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted, modifier = Modifier.padding(top = 2.dp)) }
        val hs = heads
        if (target.path != null && hs != null) {
            Text("UNDER", fontSize = TextCaption, letterSpacing = 1.sp, fontFamily = FontFamily.Monospace, color = Muted, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                hs.forEach { h ->
                    val name = h.trimStart('#').trim()
                    val on = target.heading.equals(name, ignoreCase = true)
                    HeadChip(h, on) { onChange(r.copy(addTo = target.copy(heading = name))) }
                }
                HeadChip("End of note", target.heading == null) { onChange(r.copy(addTo = target.copy(heading = null))) }
            }
        }
        Text("PREVIEW", fontSize = TextCaption, letterSpacing = 1.sp, fontFamily = FontFamily.Monospace, color = Muted, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Bg).padding(12.dp)) {
            target.heading?.let { Text("## $it", fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted) }
            NoteAppend.entry(note, LocalDate.now()).forEach { Text(it, fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Green) }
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
        label, fontSize = TextSmall, maxLines = 1, color = if (on) Primary else Muted,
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
                    if (shown.isEmpty()) Text("No notes found", color = Muted, fontSize = TextSmall, modifier = Modifier.padding(vertical = 10.dp))
                    shown.forEach { n ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(n) }.padding(vertical = 8.dp)) {
                            Text(n.title, fontSize = TextBody)
                            Text(n.folder, fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted)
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
            Text(title, fontSize = TextBody, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("✕", color = Muted, fontSize = TextBody, modifier = Modifier.minimumInteractiveComponentSize().clickable(onClick = onRemove).padding(start = 10.dp))
        }
        (if (long && !all) lines.take(12) else lines).forEach { l ->
            val t = l.trimEnd()
            when {
                t.isBlank() -> Box(Modifier.height(4.dp))
                t.startsWith("#") -> Text(t.trimStart('#').trim(), fontSize = TextSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                t.trimStart().startsWith("- ") || t.trimStart().startsWith("* ") ->
                    Text("• " + t.trimStart().drop(2), fontSize = TextCaption, color = Muted, lineHeight = 18.sp, modifier = Modifier.padding(start = 6.dp))
                else -> Text(t, fontSize = TextCaption, color = Muted, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (long) Text(if (all) "Show less" else "Show all", fontSize = TextCaption, color = Primary,
            modifier = Modifier.clickable { all = !all }.padding(top = 6.dp))
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("→ ${VaultWriter.INBOX}/$title.md", fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Primary,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("Edit ✎", fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Primary,
                modifier = Modifier.clickable(onClick = onEdit).padding(start = 10.dp))
        }
        Text("Your own words are kept, folded at the bottom of the note.", fontSize = TextCaption, color = Muted, modifier = Modifier.padding(top = 4.dp))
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
            Text(text, fontSize = TextSmall, modifier = Modifier.weight(1f, fill = false))
            tag?.let { Text(" $it", fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Purple) }
        }
        trailing?.let {
            Text(it, fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted,
                modifier = Modifier.clip(CircleShape).border(1.dp, Outline, CircleShape).padding(horizontal = 7.dp, vertical = 2.dp))
        }
        Text("✕", color = Muted, fontSize = TextBody, modifier = Modifier.minimumInteractiveComponentSize().clickable(onClick = onRemove).padding(start = 10.dp))
    }
}
