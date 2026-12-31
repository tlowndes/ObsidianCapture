package uk.tomlowndes.capture.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.tomlowndes.capture.Card
import uk.tomlowndes.capture.CardDeck
import uk.tomlowndes.capture.FlightNotes
import uk.tomlowndes.capture.Flashcards
import uk.tomlowndes.capture.Grade
import uk.tomlowndes.capture.Habits
import uk.tomlowndes.capture.MonthPatterns
import uk.tomlowndes.capture.Pattern
import uk.tomlowndes.capture.Patterns
import uk.tomlowndes.capture.VaultIo
import uk.tomlowndes.capture.VaultTasks
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

// ---- What helps you (wellbeing-v1) ----

/** Last month's patterns: the saved note, else asks Claude once and saves it. Blocking. */
internal fun loadOrMakePatterns(state: AppState, today: LocalDate): MonthPatterns? {
    val v = state.vault ?: return null
    val m = Patterns.lastMonth(today)
    Patterns.load(v, m)?.let { return it }
    if (!hasClaude(state)) return null
    val habits = runCatching { Habits.load(v) }.getOrNull()
    val focus = runCatching { FlightNotes.loadSince(v, m.atDay(1)) }.getOrDefault(emptyList())
    val done = runCatching { state.writer()!!.listTaskLists().done }.getOrDefault(emptyList())
        .filter { it.done?.let { d -> YearMonth.from(d) == m } == true }
    val p = Patterns.parse(deskAsk(state, Patterns.facts(m, habits, focus, done), Patterns.SYSTEM), m) ?: return null
    if (p.patterns.isNotEmpty()) Patterns.save(v, p, today)
    return p.takeIf { it.patterns.isNotEmpty() }
}

@Composable
internal fun HelpsCardDesk(p: MonthPatterns, onAll: () -> Unit, onClose: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().padding(bottom = 14.dp).clip(shape).background(Surface1).border(1.dp, Purple.copy(alpha = .5f), shape)
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("What helped in ${Patterns.monthName(p.month)}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextMain, modifier = Modifier.weight(1f))
            TextAction("See all ${p.patterns.size}", onClick = onAll)
            TextAction("✕", Muted, onClick = onClose)
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            p.patterns.take(3).forEach { pt -> Box(Modifier.weight(1f)) { PatternLine(pt) } }
        }
    }
}

@Composable
private fun PatternLine(pt: Pattern) {
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(pt.emoji.ifEmpty { if (pt.helps) "↑" else "↓" }, fontSize = 17.sp)
        Column(Modifier.weight(1f)) {
            Text(pt.title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = if (pt.helps) TextMain else Amber)
            Text(pt.detail, fontSize = 12.sp, color = Muted)
        }
    }
}

@Composable
internal fun HelpsDialog(state: AppState, p: MonthPatterns, onDone: () -> Unit) {
    WideDialog(Patterns.monthName(p.month), p.summary.ifEmpty { null }, onDone) {
        if (p.helps.isNotEmpty()) { MonoHead("Helps"); p.helps.forEach { PatternLine(it) } }
        if (p.drags.isNotEmpty()) { Box(Modifier.height(12.dp)); MonoHead("Drags", Amber); p.drags.forEach { PatternLine(it) } }
        Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Saved in ${Patterns.path(p.month)}", fontSize = 12.sp, color = Muted, modifier = Modifier.weight(1f))
            TextAction("Open in Obsidian") { state.openInObsidian(Patterns.path(p.month)) }
        }
    }
}

@Composable
private fun MonoHead(text: String, colour: androidx.compose.ui.graphics.Color = Primary) =
    Text(text.uppercase(), fontSize = 12.sp, letterSpacing = 1.4.sp, fontFamily = FontFamily.Monospace, color = colour, modifier = Modifier.padding(top = 4.dp))

// ---- Flashcards (growth-v1) ----

/** Today's cards: Space flips, 1 / 2 / 3 grade (Again, Hard, Got it). Decks without cards can ask Claude for 5. */



/** Cards due today, or null when there are no #learn notes. Blocking. */
internal fun dueCardCount(state: AppState): Int? {
    val v = state.vault ?: return null
    return runCatching { Flashcards.decks(v, File(state.prefs.cacheDir, "vault-index.json")) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { Flashcards.dueToday(it, LocalDate.now()).size }
}

