package uk.tomlowndes.capture.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.tomlowndes.capture.SortItem
import uk.tomlowndes.capture.SortNotes
import uk.tomlowndes.capture.SortTab
import uk.tomlowndes.capture.VaultIo
import java.time.LocalDate

/** Sort notes on Windows (hangar-triage-v2): the same queue and actions as the phone, one card at a time. */
@Composable
fun SortNotesPane(state: AppState) {
    val today = LocalDate.now()
    var tab by remember { mutableStateOf(SortTab.READ_LATER) }
    var kept by remember { mutableStateOf(setOf<String>()) }
    var queue by remember { mutableStateOf<List<SortItem>?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(tab, state.vault, state.changes, reload) {
        val v = state.vault
        queue = null
        queue = if (v == null) emptyList() else withContext(Dispatchers.IO) {
            runCatching { SortNotes.queue(v, tab, today, kept) }.getOrDefault(emptyList())
        }
    }

    fun act(run: () -> Unit) {
        runCatching { withContext(Dispatchers.IO) { run() } }
        state.changed()
        reload++
    }

    val v = state.vault
    Column(Modifier.fillMaxSize().padding(28.dp)) {
        Text("Sort notes", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextMain)
        Text("Read later, old and untagged notes, one at a time", fontSize = 13.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SortTab.entries.forEach { t ->
                Text(t.label, fontSize = 13.sp, fontWeight = if (t == tab) FontWeight.Bold else FontWeight.Normal,
                    color = if (t == tab) OnPrimary else TextMain,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (t == tab) Primary else Surface2)
                        .clickable { tab = t }.padding(horizontal = 12.dp, vertical = 7.dp))
            }
        }
        val item = queue?.firstOrNull()
        when {
            v == null -> Text("Pick your vault folder in Settings first", color = Muted, modifier = Modifier.padding(top = 20.dp))
            queue == null -> Text("Loading…", color = Muted, modifier = Modifier.padding(top = 20.dp))
            item == null -> Text("Nothing to sort here.", color = Muted, modifier = Modifier.padding(top = 20.dp))
            else -> Column(Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(20.dp)).background(Surface1)
                .border(1.dp, Outline, RoundedCornerShape(20.dp)).padding(18.dp)) {
                if (item.old) Text("Over a year old", fontSize = 12.sp, color = Primary)
                Text(item.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextMain, modifier = Modifier.padding(top = 4.dp))
                Text(item.excerpt, fontSize = 14.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
                if (item.suggestedTags.isNotEmpty()) {
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item.suggestedTags.forEach { t ->
                            SortChip("#$t", primary = true) { act { VaultIo.write(v, item.path, VaultIo.read(v, item.path).trimEnd() + " #$t\n") }; kept = kept + item.path }
                        }
                    }
                }
                if (item.linkedFrom.isNotEmpty()) {
                    Text("Linked from " + item.linkedFrom.joinToString(", ") { "[[$it]]" }, fontSize = 13.sp, color = Muted, modifier = Modifier.padding(top = 10.dp))
                }
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SortChip("Keep") { kept = kept + item.path; reload++ }
                    SortChip("Move to 05 - Resources") { act { v.move(item.path, "05 - Resources") }; kept = kept + item.path }
                    SortChip("Archive") { act { v.move(item.path, "99 - Meta/Archive") }; kept = kept + item.path }
                    SortChip("Trash", danger = true) { act { v.delete(item.path) }; kept = kept + item.path }
                }
            }
        }
    }
}

@Composable
private fun SortChip(label: String, primary: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
    Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        color = if (primary) OnPrimary else if (danger) Color(0xFFFF8A80) else TextMain,
        modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(if (primary) Primary else Surface2)
            .clickable { onClick() }.padding(horizontal = 14.dp, vertical = 10.dp))
}
