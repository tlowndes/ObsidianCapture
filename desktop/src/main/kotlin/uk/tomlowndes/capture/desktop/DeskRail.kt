package uk.tomlowndes.capture.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import uk.tomlowndes.capture.Places
import uk.tomlowndes.capture.TaskItem
import uk.tomlowndes.capture.TicketRail
import java.time.LocalDate

private val RailBg = Color(0xFF1B1912)
private val RailLine = Color(0xFF4A4230)

/**
 * Ticket Rail on top of the Deck (deck-ticket-rail-hero-v1, windows-catchup-v2): up to three tickets, late first, in the
 * paper look, each with Clear. Print N (today's not printed yet), New and Open › sit in the top line; with no printer
 * picked it's just the list. An empty rail is one short line.
 */
@Composable
internal fun DeskRailCard(state: AppState, open: List<TaskItem>) {
    val v = state.vault ?: return
    val today = LocalDate.now()
    val places = loaded(state, "Couldn't read where things live") { runCatching { Places.load(v) }.getOrNull() }
    val tasks = open
    val rail = TicketRail.onRail(tasks).sortedBy { it.due ?: LocalDate.MAX }
    val toPrint = TicketRail.morningRun(tasks, today)
    if (rail.isEmpty() && toPrint.isEmpty()) return
    val printer = state.prefs.printerAddress != null
    fun openRail() { state.taskNote = null; state.tab = Tab.RAIL }
    fun clear(t: TaskItem) = state.scope.launch {
        val c = state.io("Couldn't clear it") { state.writer()!!.completeTask(t, state.prefs.recurring) } ?: return@launch
        state.changed()
        state.offerUndo("Ticket cleared") { state.io { state.writer()!!.restoreTask(t, c) }; state.changed() }
    }
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().padding(bottom = 14.dp).clip(shape).background(RailBg).border(1.dp, RailLine, shape)
            .padding(horizontal = 16.dp, vertical = if (rail.isEmpty()) 10.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (rail.isEmpty()) "TICKET RAIL · NOTHING ON THE RAIL" else "TICKET RAIL · ${rail.size}",
                fontSize = 12.sp, letterSpacing = 1.4.sp, fontFamily = FontFamily.Monospace, color = RailPaper, modifier = Modifier.weight(1f)
            )
            if (printer && toPrint.isNotEmpty()) RailChip("🖨 Print ${toPrint.size}", filled = true) { printTickets(state, toPrint) }
            if (printer) RailChip("＋ New") { openRail() }
            RailChip("Open ›") { openRail() }
        }
        rail.take(3).forEach { t ->
            val id = TicketRail.railId(t.raw) ?: return@forEach
            val (slot, _) = TicketRail.slot(t.due, today)
            PaperTicket(TicketRail.code(id), t.text, slot, later = TicketRail.isLater(t, today), late = slot.startsWith("LATE")) { clear(t) }
        }
        if (rail.size > 3) Text("+${rail.size - 3} more", fontSize = 12.sp, color = RailPaper,
            modifier = Modifier.clip(CircleShape).hand().clickable { openRail() }.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

@Composable
private fun RailChip(text: String, filled: Boolean = false, onClick: () -> Unit) {
    Text(
        text, fontSize = 13.sp, fontWeight = if (filled) FontWeight.Bold else FontWeight.Normal, color = if (filled) Ink else RailPaper,
        modifier = Modifier.clip(CircleShape).then(if (filled) Modifier.background(RailPaper) else Modifier.border(1.dp, Color(0xFF5A5038), CircleShape))
            .hand().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp)
    )
}
