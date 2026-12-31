package uk.tomlowndes.capture

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * One search for everything: tools and settings, open tasks and notes (stage 3, rest-v1-6-finding).
 * Tapping a tool opens its page; tapping a note adds a task or a line to it.
 */
@Composable
fun SearchScreen(vault: Uri?, snack: SnackbarHostState, onOpen: (Sub) -> Unit, onSettings: () -> Unit, onRead: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var notes by remember { mutableStateOf<List<VaultNote>?>(null) }
    var tasks by remember { mutableStateOf<List<TaskItem>>(emptyList()) }
    var saved by remember { mutableStateOf<List<SavedArticle>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<VaultNote?>(null) }
    var chip by remember { mutableStateOf("All") }
    val focus = remember { FocusRequester() }

    LaunchedEffect(vault) {
        val uri = vault ?: return@LaunchedEffect
        withContext(Dispatchers.IO) { runCatching { Triple(VaultWriter(ctx, uri).allNotes(), VaultWriter(ctx, uri).listTasks(), ReadStore(ctx, uri).list()) } }
            .onSuccess { notes = it.first; tasks = it.second; saved = it.third }
            .onFailure { notes = emptyList(); snack.showSnackbar("Couldn't read the vault: ${it.message}") }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val tools = remember(query) { Finder.tools(query) }
    val taskHits = remember(tasks, query) { Finder.tasks(tasks, query) }
    val noteHits = remember(notes, query) { NoteSearch.match(notes.orEmpty(), query, limit = 10) }
    val savedHits = remember(saved, query) { Finder.saved(saved, query) }
    val nothing = query.isNotBlank() && tools.isEmpty() && taskHits.isEmpty() && noteHits.isEmpty() && savedHits.isEmpty()

    /** Ticks a task from the results, with Undo, the same way Tasks does. */
    fun tick(t: TaskItem) {
        val uri = vault ?: return
        tasks = tasks - t
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { TaskOps.complete(VaultWriter(ctx, uri), t, AppPrefs(ctx).recurring) } }
            val c = r.getOrElse { tasks = tasks + t; snack.showSnackbar("Failed: ${it.message}"); return@launch }
            if (snack.showSnackbar(c.message, "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                withContext(Dispatchers.IO) { runCatching { c.undo(VaultWriter(ctx, uri)) } }.onSuccess { tasks = tasks + t }
                    .onFailure { snack.showSnackbar("Couldn't undo: ${it.message}") }
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                modifier = Modifier.weight(1f).focusRequester(focus), shape = RoundedCornerShape(14.dp),
                leadingIcon = { Icon(Icons.Outlined.Search, null, tint = Muted) },
                placeholder = { Text("Notes, tasks, tools, settings", color = Muted, maxLines = 1) }, singleLine = true, colors = fieldColors()
            )
            TextButton(onClick = onClose) { Text("Close", fontSize = TextLink, fontWeight = FontWeight.SemiBold, color = Primary) }
        }
        Row(Modifier.padding(top = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf("All", "Notes", "Tasks", "Tools", "Settings").forEach { c -> AppChip(chip == c, { chip = c }, { Text(c) }) }
        }
        if (vault == null) Text("Pick your vault in Settings to search notes and tasks.", fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 10.dp))
        else if (notes == null) Text("Reading the vault…", fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 10.dp))
        if (nothing) Text("Nothing matches. Try one word.", color = Muted, modifier = Modifier.padding(top = 20.dp))
        // Private notes stay out of search (care-welcome-v1); say where they are instead.
        NoteIndex.privateHint(query)?.let { Text(it, fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 10.dp)) }
        fun shows(vararg c: String) = chip == "All" || chip in c
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (taskHits.isNotEmpty() && shows("Tasks")) {
                item { SectionLabel("Tasks") }
                items(taskHits, key = { "t" + it.raw }) { t ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TickBox(false, { tick(t) })
                        Column(Modifier.weight(1f)) {
                            Text(Loan.describe(t.raw) ?: t.text, fontSize = TextBody, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            t.due?.let { Text("Due " + dueLabel(it).let { d -> if (d.first().isDigit()) d else d.replaceFirstChar(Char::lowercase) }, fontSize = TextSmall, color = Muted) }
                        }
                    }
                    HorizontalDivider(color = Outline)
                }
            }
            if (noteHits.isNotEmpty() && shows("Notes")) {
                item { SectionLabel(if (query.isBlank()) "Notes · ${"%,d".format(notes?.size ?: 0)}" else "Notes") }
                items(noteHits, key = { "n" + it.path }) { n ->
                    FoundLine(VaultTasks.noteName(n.path), NoteSearch.folder(n.path)) { picked = n }
                }
            }
            if (savedHits.isNotEmpty() && shows("Notes")) {
                item { SectionLabel("Saved to read") }
                items(savedHits, key = { "s" + it.ref.toString() }) { a -> FoundLine(a.title, "${a.words / 200 + 1} min") { onRead() } }
            }
            listOf("Tools" to false, "Settings" to true).forEach { (name, setting) ->
                val hits = tools.filter { it.isSetting == setting }
                if (hits.isNotEmpty() && shows(name)) {
                    item { SectionLabel(name) }
                    items(hits, key = { "o" + it.label }) { t ->
                        val e = Element.values().firstOrNull { it.label == t.label }
                        RowSurface(
                            t.label, icon = e?.icon ?: if (setting) "⚙" else null, iconColour = e?.tool?.colour() ?: Primary,
                            modifier = Modifier.padding(bottom = 8.dp), onClick = { if (t.sub == null) onSettings() else onOpen(t.sub) },
                            trailing = { Text("›", fontSize = TextTitle, color = Muted) }
                        )
                    }
                }
            }
        }
    }

    picked?.let { n ->
        AddToNoteDialog(n, onDismiss = { picked = null }) { text, asTask, due ->
            val uri = vault ?: return@AddToNoteDialog
            picked = null
            scope.launch {
                withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).addToNote(n, text, asTask, due) } }
                    .onSuccess { snack.showSnackbar((if (asTask) "Task added to " else "Added to ") + VaultTasks.noteName(n.path)) }
                    .onFailure { snack.showSnackbar("Failed: ${it.message}") }
            }
        }
    }
}

/** A plain result line: the name, and where it is on the right. */
@Composable
private fun FoundLine(title: String, right: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 2.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(title, fontSize = TextBody, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (right.isNotEmpty()) Text(right, fontSize = TextSmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
    }
    HorizontalDivider(color = Outline)
}

@Composable
internal fun AddToNoteDialog(note: VaultNote, onDismiss: () -> Unit, onAdd: (String, Boolean, LocalDate?) -> Unit) {
    var asTask by remember { mutableStateOf(true) }
    var text by remember { mutableStateOf("") }
    var due by remember { mutableStateOf<LocalDate?>(null) }
    var picking by remember { mutableStateOf(false) }
    if (picking) {
        PickDateDialog(due, onPick = { due = it; picking = false }, onDismiss = { picking = false })
        return
    }
    val today = LocalDate.now()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface1,
        title = { Text(VaultTasks.noteName(note.path), fontSize = TextTitle, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PillSwitch(listOf("Task", "Line"), if (asTask) 0 else 1) { asTask = it == 0 }
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp), minLines = 2, colors = fieldColors(),
                    label = { Text(if (asTask) "What needs doing?" else "Add to the end of the note") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
                )
                if (asTask) {
                    val custom = due != null && due != today && due != today.plusDays(1)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppChip(due == today, { due = if (due == today) null else today }, { Text("Today") })
                        AppChip(due == today.plusDays(1), { due = if (due == today.plusDays(1)) null else today.plusDays(1) }, { Text("Tomorrow") })
                        AppChip(custom, { picking = true }, { Text(if (custom) dueLabel(due!!) else "Date") })
                    }
                    Text("Goes under ## Tasks if the note has one, otherwise at the end.", fontSize = TextCaption, color = Muted)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(text.trim(), asTask, if (asTask) due else null) }, enabled = text.isNotBlank()) {
                Text("Add", color = Primary, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted) } }
    )
}
