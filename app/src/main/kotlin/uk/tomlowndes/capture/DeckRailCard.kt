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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
            val open = l.open
            return DeckRail(TicketRail.deckOrder(open), TicketRail.morningRun(PhoneSkips.without(ctx, open), today))
        }
    }
}

/**
 * Ticket Rail as a small row on the Deck. It stays when the rail is empty (deck-tools-v1).
 * The row opens Ticket Rail. Print stays here when a morning run is waiting, with a proper tap target.
 * New used to do the same thing as opening the row, so it isn't repeated here. Clear stays on the Ticket Rail page.
 */
@Composable
internal fun DeckRailCard(vault: Uri?, snack: SnackbarHostState, refresh: Int, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var rail by remember { mutableStateOf<DeckRail?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var printing by remember { mutableStateOf<String?>(null) }
    val printer = remember { SlipPrinter.saved(ctx) != null }
    LaunchedEffect(vault, refresh, reload) {
        val uri = vault ?: return@LaunchedEffect
        rail = withContext(Dispatchers.IO) { runCatching { DeckRail.load(ctx, uri) }.getOrNull() }
    }
    val r = rail ?: DeckRail(emptyList(), emptyList())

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

    val shape = RoundedCornerShape(14.dp)
    val status = when { rail == null -> ""; r.tickets.isEmpty() -> " · nothing waiting to print"; else -> " · ${r.tickets.size} waiting to print" }
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(shape).background(Surface1).border(1.dp, Outline, shape)
            .clickable(onClick = onOpen).padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("▤", fontSize = TextBody, color = Paper)
        Text("Ticket Rail$status", fontSize = TextBody, maxLines = 1, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
        if (printer && r.toPrint.isNotEmpty()) Text(
            printing ?: "Print ${r.toPrint.size}",
            fontSize = TextBody, fontWeight = FontWeight.Bold, color = PaperInk, maxLines = 1,
            modifier = Modifier.clip(CircleShape).background(Paper).clickable { printRun() }
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) else Text("Open ›", fontSize = TextSmall, color = Primary, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp))
    }
}
