package uk.tomlowndes.capture

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** What the Deck's Ticket Rail card shows: tickets on the rail (most overdue first) and the morning run waiting. */
internal data class DeckRail(val tickets: List<TaskItem>, val toPrint: List<TaskItem>) {
    companion object {
        fun load(ctx: Context, vault: Uri, today: LocalDate = LocalDate.now()): DeckRail {
            val l = VaultWriter(ctx, vault).listTaskLists()
            val open = Places.forBills(l.open, runCatching { PhonePlaces.load(ctx, vault, AppPrefs(ctx)) }.getOrNull())
            return DeckRail(TicketRail.deckOrder(open), TicketRail.morningRun(open, today))
        }
    }
}

private const val DECK_RAIL_MAX = 3
private val RailEdge = Color(0xFF5C5238)
private val RailTop = Color(0xFF2A2618)

/**
 * Ticket Rail on the Deck (deck-ticket-rail-hero-v1), where Next step used to be: up to three tickets on the rail
 * with Clear (and Undo), and Print (the morning run, once a printer is paired), New and Open in the top line.
 * With nothing on the rail it shrinks to one row.
 */
@Composable
internal fun DeckRailCard(vault: Uri?, snack: SnackbarHostState, refresh: Int, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { AppPrefs(ctx) }
    var rail by remember { mutableStateOf<DeckRail?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var printing by remember { mutableStateOf<String?>(null) }
    val printer = remember { SlipPrinter.saved(ctx) != null }
    LaunchedEffect(vault, refresh, reload) {
        val uri = vault ?: return@LaunchedEffect
        rail = withContext(Dispatchers.IO) { runCatching { DeckRail.load(ctx, uri) }.getOrNull() }
    }
    val r = rail ?: return
    val today = LocalDate.now()

    fun clear(t: TaskItem) {
        val uri = vault ?: return
        val id = TicketRail.railId(t.raw) ?: return
        scope.launch {
            val res = runCatching { TicketClear.clear(ctx, uri, prefs, id) }
                .getOrElse { snack.showSnackbar("Couldn't clear it: ${it.message}"); return@launch }
            if (res is ClearResult.Cleared) {
                reload++
                if (snack.showSnackbar("${TicketRail.code(id)} cleared", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                    runCatching { TicketClear.undo(ctx, uri, res) }.onFailure { snack.showSnackbar("Couldn't undo: ${it.message}") }
                    reload++
                }
            } else reload++
        }
    }

    fun printRun() {
        val uri = vault ?: return
        if (printing != null || r.toPrint.isEmpty()) return
        printing = "Printing…"
        scope.launch {
            val res = runCatching { TicketPrint.print(ctx, uri, r.toPrint) { printing = it } }
            printing = null
            res.fold({ n -> snack.showSnackbar(if (n == 1) "1 ticket printed" else "$n tickets printed") }, { snack.showSnackbar(it.message ?: "Printing failed") })
            reload++
        }
    }

    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().padding(top = 12.dp).clip(shape)
            .background(Brush.linearGradient(listOf(RailTop, Surface1))).border(1.dp, RailEdge, shape)
            .clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 11.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (r.tickets.isEmpty()) "TICKET RAIL · NOTHING ON IT" else "TICKET RAIL · ${r.tickets.size}",
                color = Paper, fontSize = 11.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.5.sp, maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            if (printer && r.toPrint.isNotEmpty()) RailChip(printing ?: "🖨 Print ${r.toPrint.size}", filled = true) { printRun() }
            RailChip("＋ New") { onOpen() }
            RailChip("Open ›") { onOpen() }
        }
        r.tickets.take(DECK_RAIL_MAX).forEach { t ->
            val id = TicketRail.railId(t.raw) ?: return@forEach
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(8.dp)).background(Paper)
                    .clickable(onClick = onOpen).padding(start = 10.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(TicketRail.code(id), color = PaperInk, fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace,
                    modifier = Modifier.width(70.dp))
                Text(Tags.strip(t.text), color = PaperInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(TicketRail.slot(t.due, today).first, color = PaperInk.copy(alpha = 0.6f), fontSize = 10.sp, fontFamily = FontFamily.Monospace,
                    maxLines = 1, modifier = Modifier.padding(start = 6.dp).weight(1f))
                Text("Clear", color = PaperInk, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(CircleShape).clickable { clear(t) }.padding(horizontal = 10.dp, vertical = 4.dp))
            }
        }
        if (r.tickets.size > DECK_RAIL_MAX) Text("+${r.tickets.size - DECK_RAIL_MAX} more", color = Muted, fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun RailChip(text: String, filled: Boolean = false, onClick: () -> Unit) {
    Text(
        text, fontSize = 11.5.sp, maxLines = 1, fontWeight = if (filled) FontWeight.Bold else FontWeight.Normal,
        color = if (filled) PaperInk else Paper,
        modifier = Modifier.clip(CircleShape).background(if (filled) Paper else Color.Transparent)
            .border(1.dp, if (filled) Paper else RailEdge, CircleShape).clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}
