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
import androidx.compose.material3.SnackbarHostState
import uk.tomlowndes.capture.Surface2
import uk.tomlowndes.capture.Outline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.tomlowndes.capture.SortNotes
import uk.tomlowndes.capture.Primary
import uk.tomlowndes.capture.SortTab
import uk.tomlowndes.capture.Vault
import uk.tomlowndes.capture.VaultIo
import java.time.LocalDate

/**
 * Sort notes in Hangar (hangar-triage-v2): one note at a time. Keep hides it for this visit, a folder chip files it,
 * a tag chip adds it to the note, Archive moves it to 99 - Meta/Archive, Trash deletes it. Tabs: Read later, Old, No tags.
 */
@Composable
fun SortNotesScreen(vault: Uri?, snack: SnackbarHostState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    var tab by remember { mutableStateOf(SortTab.READ_LATER) }
    var kept by remember { mutableStateOf(setOf<String>()) }
    var queue by remember { mutableStateOf<List<SortItem>?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(tab, vault, reload) {
        queue = null
        val tree = vault
        queue = if (tree == null) emptyList() else withContext(Dispatchers.IO) {
            runCatching { SortNotes.queue(appVault(ctx, tree), tab, today, kept) }.getOrDefault(emptyList())
        }
    }

    fun act(item: SortItem, verb: String, run: (Vault) -> Unit) {
        val tree = vault ?: return
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { run(appVault(ctx, tree)) } }
            snack.showSnackbar("$verb: ${item.title}")
            kept = kept + item.path
            reload++
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("← Hangar", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { onBack() }.padding(bottom = 8.dp))
            Text("${queue?.size ?: 0} left", fontSize = 13.sp)
        }
        Text("Sort notes", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SortTab.entries.forEach { t ->
                Text(t.label, fontSize = 13.sp, fontWeight = if (t == tab) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (t == tab) Primary else Surface1)
                        .clickable { tab = t }.padding(horizontal = 12.dp, vertical = 7.dp))
            }
        }
        val item = queue?.firstOrNull()
        when {
            queue == null -> Text("Loading…", color = Muted, modifier = Modifier.padding(top = 20.dp))
            vault == null -> Text("Open Flight Deck once and pick your vault first", color = Muted, modifier = Modifier.padding(top = 20.dp))
            item == null -> Text("Nothing to sort here.", color = Muted, modifier = Modifier.padding(top = 20.dp))
            else -> SortCard(item,
                onKeep = { kept = kept + item.path; reload++ },
                onFile = { folder -> act(item, "Moved to $folder") { v -> v.move(item.path, folder) } },
                onTag = { tag -> act(item, "Tagged #$tag") { v -> VaultIo.write(v, item.path, VaultIo.read(v, item.path).trimEnd() + " #$tag\n") } },
                onArchive = { act(item, "Archived") { v -> v.move(item.path, "99 - Meta/Archive") } },
                onTrash = { act(item, "Moved to Sort trash") { v -> v.move(item.path, SortNotes.TRASH) } })
        }
    }
}

@Composable
private fun SortCard(item: SortItem, onKeep: () -> Unit, onFile: (String) -> Unit, onTag: (String) -> Unit, onArchive: () -> Unit, onTrash: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(20.dp)).background(Surface1)
        .border(1.dp, Outline, RoundedCornerShape(20.dp)).padding(16.dp)) {
        if (item.old) Text("Over a year old", fontSize = 12.sp, color = Primary)
        Text(item.title, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
        Text(item.excerpt, fontSize = 14.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
        if (item.suggestedTags.isNotEmpty()) {
            Text("Suggested tags", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item.suggestedTags.forEach { t -> Chip("#$t") { onTag(t) } }
            }
        }
        if (item.linkedFrom.isNotEmpty()) {
            Text("Linked from " + item.linkedFrom.joinToString(", ") { "[[$it]]" }, fontSize = 13.sp, color = Muted, modifier = Modifier.padding(top = 10.dp))
        }
        Text("Keep", fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp).clip(RoundedCornerShape(14.dp))
            .background(Surface2).clickable { onKeep() }.padding(horizontal = 16.dp, vertical = 12.dp))
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Archive") { onArchive() }
            Chip("Trash") { onTrash() }
        }
        Text("Move to 05 - Resources", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 12.dp))
        Chip("05 - Resources") { onFile("05 - Resources") }
    }
}

@Composable
private fun Chip(label: String, onClick: () -> Unit) {
    Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(14.dp)).background(Surface2).clickable { onClick() }.padding(horizontal = 14.dp, vertical = 10.dp))
}
