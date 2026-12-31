package uk.tomlowndes.capture

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Sort notes in Hangar (hangar-triage-v2): one note at a time. Keep hides it (an old note asks again after a year),
 * Move files it into the suggested folder or one you choose, Add backlink links it to a note with a shared word,
 * tag chips add a tag, Archive and Trash move it to 99 - Meta, and Undo puts the last move back.
 */
@Composable
fun SortNotesScreen(vault: Uri?, snack: SnackbarHostState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    var tab by remember { mutableStateOf(SortTab.READ_LATER) }
    var queue by remember { mutableStateOf<List<SortItem>?>(null) }
    var folders by remember { mutableStateOf<List<String>>(emptyList()) }
    var choosing by remember { mutableStateOf(false) }
    var undo by remember { mutableStateOf<SortMove?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(tab, vault, reload) {
        val tree = vault
        queue = null
        if (tree == null) { queue = emptyList(); return@LaunchedEffect }
        val (items, all) = withContext(Dispatchers.IO) {
            runCatching {
                val v = appVault(ctx, tree)
                SortNotes.queue(v, tab, today, emptySet(), SortNotes.kept(v.read(DeckConfig.PATH))) to SortNotes.folders(v)
            }.getOrDefault(emptyList<SortItem>() to emptyList())
        }
        queue = items
        folders = all
    }

    /** Runs [write] on the vault, then shows the result and moves on to the next card. */
    fun act(item: SortItem, message: String, write: (Vault) -> SortMove?) {
        val tree = vault ?: return
        scope.launch {
            val moved = withContext(Dispatchers.IO) { runCatching { write(appVault(ctx, tree)) }.getOrNull() }
            undo = moved
            snack.showSnackbar(message)
            reload++
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("← Hangar", fontSize = TextBody, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { onBack() }.padding(bottom = 8.dp))
            Text("${queue?.size ?: 0} left", fontSize = TextSmall)
        }
        Text("Sort notes", fontSize = TitleSize, fontWeight = FontWeight.Bold)
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SortTab.entries.forEach { t ->
                Text(t.label, fontSize = TextSmall, fontWeight = if (t == tab) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (t == tab) Primary else Surface1)
                        .clickable { tab = t }.padding(horizontal = 12.dp, vertical = 7.dp))
            }
        }
        undo?.let { m ->
            Row(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(16.dp)).background(Surface2).padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Moved to ${SortNotes.folderOf(m.to).ifBlank { "the vault" }}", fontSize = TextBody)
                Text("Undo", fontSize = TextBody, fontWeight = FontWeight.Bold, color = Primary,
                    modifier = Modifier.clickable {
                        val tree = vault ?: return@clickable
                        scope.launch {
                            withContext(Dispatchers.IO) { runCatching { SortNotes.undo(appVault(ctx, tree), m) } }
                            undo = null
                            reload++
                        }
                    })
            }
        }
        val item = queue?.firstOrNull()
        when {
            queue == null -> Text("Loading…", color = Muted, modifier = Modifier.padding(top = 20.dp))
            vault == null -> Text("Open Flight Deck once and pick your vault first", color = Muted, modifier = Modifier.padding(top = 20.dp))
            item == null -> Text("Nothing to sort here.", color = Muted, modifier = Modifier.padding(top = 20.dp))
            else -> SortCard(item, folders, choosing,
                onStillRelevant = {
                    val tree = vault ?: return@SortCard
                    scope.launch {
                        withContext(Dispatchers.IO) { runCatching { SortNotes.keep(appVault(ctx, tree), item.path, today) } }
                        reload++
                    }
                },
                onKeep = {
                    val tree = vault ?: return@SortCard
                    scope.launch {
                        withContext(Dispatchers.IO) { runCatching { SortNotes.keep(appVault(ctx, tree), item.path, today) } }
                        reload++
                    }
                },
                onChoose = { choosing = !choosing },
                onMove = { folder -> act(item, "Moved to $folder") { v -> SortMove(item.path, v.move(item.path, folder)) } },
                onTag = { tag -> act(item, "Tagged #$tag") { v ->
                    VaultIo.write(v, item.path, VaultIo.read(v, item.path).trimEnd() + " #$tag\n"); null } },
                onBacklink = { target -> act(item, "Linked to [[$target]]") { v ->
                    VaultIo.write(v, item.path, SortNotes.addBacklink(VaultIo.read(v, item.path), target)); null } },
                onArchive = { act(item, "Archived") { v -> SortMove(item.path, v.move(item.path, SortNotes.ARCHIVE)) } },
                onTrash = { act(item, "Moved to Sort trash") { v -> SortMove(item.path, v.move(item.path, SortNotes.TRASH)) } })
        }
    }
}

@Composable
private fun SortCard(
    item: SortItem, folders: List<String>, choosing: Boolean,
    onStillRelevant: () -> Unit, onKeep: () -> Unit, onChoose: () -> Unit,
    onMove: (String) -> Unit, onTag: (String) -> Unit, onBacklink: (String) -> Unit,
    onArchive: () -> Unit, onTrash: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(20.dp)).background(Surface1)
        .border(1.dp, Outline, RoundedCornerShape(20.dp)).padding(16.dp)) {
        if (item.old) {
            Text("Over a year old · still relevant?", fontSize = TextCaption, color = Primary)
            Chip("Yes, keep it", primary = true, onClick = onStillRelevant)
        }
        Text(item.title, fontSize = TextTitle, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
        Text(item.excerpt, fontSize = TextBody, color = Muted, modifier = Modifier.padding(top = 6.dp))
        if (item.suggestedTags.isNotEmpty()) {
            Text("Suggested tags", fontSize = TextCaption, color = Muted, modifier = Modifier.padding(top = 12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { item.suggestedTags.forEach { t -> Chip("#$t") { onTag(t) } } }
        }
        if (item.linkedFrom.isNotEmpty()) {
            Text("Linked from " + item.linkedFrom.joinToString(", ") { "[[$it]]" }, fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 10.dp))
        }
        if (item.backlinkChoices.isNotEmpty()) {
            Text("Add backlink", fontSize = TextCaption, color = Muted, modifier = Modifier.padding(top = 12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { item.backlinkChoices.forEach { t -> Chip("[[$t]]") { onBacklink(t) } } }
        }
        Text("Move to", fontSize = TextCaption, color = Muted, modifier = Modifier.padding(top = 12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(item.suggestedFolder ?: "05 - Resources", primary = true) { onMove(item.suggestedFolder ?: "05 - Resources") }
            Chip(if (choosing) "Hide folders" else "Choose folder…") { onChoose() }
        }
        if (choosing) {
            folders.filter { it != item.suggestedFolder }.take(12).chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row.forEach { f -> Chip(f) { onMove(f) } } }
            }
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Keep") { onKeep() }
            Chip("Archive") { onArchive() }
            Chip("Trash") { onTrash() }
        }
    }
}

@Composable
private fun Chip(label: String, primary: Boolean = false, onClick: () -> Unit) {
    Text(label, fontSize = TextBody, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(14.dp)).background(if (primary) Primary else Surface2)
            .clickable { onClick() }.padding(horizontal = 14.dp, vertical = 10.dp))
}
