package uk.tomlowndes.capture

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** What just finished, and how to take the tick back (null when it wasn't ticked). */
private class Finished(val task: String, val minutes: Int, val done: Boolean, val ticked: Pair<TaskItem, Completion>? = null, val wasBreak: Boolean = false)

/**
 * Focus: countdown for the current session and Pause / Finish. Finishing leads on (daily-flow-v2): a tick with Undo, your
 * next pick with Start or a ten-minute break, and the next event so you know if there's time. With no timer running it
 * shows what's next above today's sessions.
 */
@Composable
fun FocusScreen(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, onStart: (TaskItem, Int) -> Unit, onDeck: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(Focus.state(ctx)) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var today by remember { mutableStateOf<List<FocusSession>>(emptyList()) }
    var asking by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf<Finished?>(null) }
    var day by remember { mutableStateOf<DaySnap?>(null) }
    val events = remember { CalendarSync.cached(ctx).flatMap { it.events } }

    suspend fun loadDay() {
        val uri = vault ?: return
        withContext(Dispatchers.IO) { runCatching { DaySnap.load(ctx, uri) } }.onSuccess { day = it }
    }
    LaunchedEffect(vault) { loadDay() }

    suspend fun loadToday() {
        val uri = vault ?: return
        today = runCatching { VaultMirror.load(ctx, uri, { today = it }) { v -> FlightNotes.loadToday(v) } }.getOrDefault(emptyList())
    }
    LaunchedEffect(vault) { loadToday() }
    LaunchedEffect(state) { while (state?.running == true) { now = System.currentTimeMillis(); delay(500) } }

    /** Logs the session, ticks the task if [done], and clears the timer. A break is only cleared. */
    fun finish(done: Boolean) {
        val s = Focus.stop(ctx) ?: return
        val wasBreak = Focus.isBreak(s)
        val task = if (done && s.raw != null && s.path != null) TaskItem(s.raw, s.task, TaskRules.due(s.raw), TaskRules.recurrence(s.raw), s.path) else null
        state = null
        finished = Finished(s.task, s.elapsedMinutes(), task != null, wasBreak = wasBreak)
        // The next one shows straight away; the reload below follows the vault.
        if (task != null) day = day?.let { d -> d.copy(tasks = d.tasks.filter { it.raw != task.raw }) }
        val uri = vault ?: return
        if (wasBreak) { scope.launch { loadDay() }; return }
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val started = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(s.startedAt), java.time.ZoneId.systemDefault())
                    FlightNotes.logFocus(appVault(ctx, uri), FocusSession(started.withSecond(0).withNano(0), s.task, s.elapsedMinutes()))
                    task?.let { VaultWriter(ctx, uri).completeTask(it, prefs.recurring) }
                }
            }
            r.onFailure { finished = null }
            r.onSuccess { c -> if (task != null && c != null) finished = finished?.let { Finished(it.task, it.minutes, true, task to c) } }
            loadToday(); loadDay()
            r.onFailure { snack.showSnackbar("Failed: ${it.message}") }
        }
    }

    /** Takes the tick back. The time stays logged, since it was spent. */
    fun undo(ticked: Pair<TaskItem, Completion>) {
        val uri = vault ?: return
        finished = null
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).restoreTask(ticked.first, ticked.second) } }
                .onFailure { snack.showSnackbar("Couldn't undo: ${it.message}") }
            loadDay()
        }
    }

    fun start(t: TaskItem, minutes: Int) { finished = null; onStart(t, minutes); state = Focus.state(ctx); now = System.currentTimeMillis() }
    fun takeBreak() { finished = null; Focus.start(ctx, Focus.BREAK, null, null, Focus.BREAK_MIN); state = Focus.state(ctx); now = System.currentTimeMillis() }

    @Composable
    fun NextUp() {
        val date = LocalDate.now()
        val q = day?.let { DayQueue.of(it.tasks, it.picks, date, prefs.laterToday) } ?: return
        val t = q.now
        HeroCard(listOfNotNull("Next", q.placeLabel).joinToString(" · "), Modifier.padding(top = 20.dp)) {
            HeroTitle(if (t == null) "Nothing left for today" else TaskViews.plainText(t))
            if (t != null) {
                val meta = taskMeta(t)
                if (meta.isNotEmpty()) Text(meta, fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted)
            }
            Row(Modifier.fillMaxWidth().padding(top = 13.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (t != null) {
                    val mins = Deck.minutes(t) ?: TaskViews.SHORT_MIN
                    HeroButton("▶ Start ${mins}m", Modifier.weight(1f), primary = true) { start(t, mins) }
                } else HeroButton("Pick another on the Deck", Modifier.weight(1f), primary = true, onClick = onDeck)
                HeroButton("Take a break") { takeBreak() }
            }
        }
        val at = LocalDateTime.now()
        UpNext.events(events, at, 10, 0).firstOrNull { !it.allDay }?.let { e ->
            Box(Modifier.padding(top = 10.dp)) {
                RowsCard(listOf {
                    QuietRow("📅", if (e.isNow(at)) e.title else "${e.title} at ${e.start.format(DateTimeFormatter.ofPattern("HH:mm"))}",
                        UpNext.soon(e, at, within = 24 * 60L), rightColour = Primary)
                })
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Muted) }
            if (finished == null) Text("Focus", fontSize = TextTitle, fontWeight = FontWeight.Bold)
        }
        val s = state
        val f = finished
        if (s == null && f != null) {
            Column(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                // Not ticked means it was stopped part way, or it was a break.
                val tick = f.done
                Box(Modifier.size(76.dp).clip(CircleShape).background(if (tick) TaskTint else PrimaryTint), contentAlignment = Alignment.Center) {
                    Text(if (tick) "✓" else if (f.wasBreak) "☕" else "⏱", fontSize = TextNumber, color = Green)
                }
                Text(if (f.wasBreak) "Break over" else f.task, fontSize = TextTitle, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 14.dp))
                if (!f.wasBreak) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (tick) "Done in ${f.minutes} min" else "${f.minutes} min logged", fontSize = TextBody, color = Muted)
                    f.ticked?.let { t ->
                        Text("Undo", fontSize = TextBody, fontWeight = FontWeight.SemiBold, color = Primary,
                            modifier = Modifier.clip(CircleShape).clickable { undo(t) }.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                }
            }
            NextUp()
            Text("Back to Deck", fontSize = TextBody, fontWeight = FontWeight.SemiBold, color = Primary, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 24.dp).clip(CircleShape).clickable(onClick = onDeck).padding(vertical = 12.dp))
            return@Column
        }
        if (s == null) NextUp()
        if (s != null) {
            val left = s.remaining(now)
            Text(s.task, fontSize = TextBody, color = Muted, modifier = Modifier.padding(top = 8.dp))
            Text(
                "%02d:%02d".format(left / 60_000, (left / 1000) % 60), fontSize = TextNumber, fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 28.dp)
            )
            Box(Modifier.fillMaxWidth().padding(top = 16.dp).height(6.dp).clip(CircleShape).background(Surface2)) {
                Box(Modifier.fillMaxWidth(((s.totalMs - left).toFloat() / s.totalMs).coerceIn(0f, 1f)).height(6.dp).background(Primary))
            }
            Text("of ${s.totalMs / 60_000} min", fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (s.running) "Pause" else "Resume", color = Muted, fontSize = TextBody, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(CircleShape).border(1.dp, Outline, CircleShape).clickable {
                        if (s.running) Focus.pause(ctx) else Focus.resume(ctx)
                        state = Focus.state(ctx)
                    }.padding(vertical = 13.dp)
                )
                Text(
                    "Finish", color = OnPrimary, fontSize = TextBody, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(CircleShape).background(Primary)
                        .clickable { if (s.raw != null) asking = true else finish(false) }.padding(vertical = 13.dp)
                )
            }
        }

        Row(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            GroupLabel("Today")
            Text("${today.sumOf { it.minutes }} min", fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted)
        }
        if (today.isNotEmpty() || s != null) ListCard {
            today.forEachIndexed { i, f ->
                if (i > 0) HorizontalDivider(color = Outline)
                SessionRow(f.at.format(DateTimeFormatter.ofPattern("HH:mm")), f.task, "${f.minutes}m")
            }
            if (s != null) {
                if (today.isNotEmpty()) HorizontalDivider(color = Outline)
                SessionRow(java.time.Instant.ofEpochMilli(s.startedAt).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
                    .format(DateTimeFormatter.ofPattern("HH:mm")), s.task, "now")
            }
        }
    }

    if (asking) AlertDialog(
        onDismissRequest = { asking = false }, containerColor = Surface1,
        title = { Text(state?.task ?: "") },
        confirmButton = { TextButton(onClick = { asking = false; finish(true) }) { Text("Done", color = Primary) } },
        dismissButton = { TextButton(onClick = { asking = false; finish(false) }) { Text("Not yet", color = Muted) } }
    )
}

@Composable
private fun SessionRow(time: String, task: String, mins: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(time, fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted)
        Text(task, fontSize = TextSmall, modifier = Modifier.weight(1f))
        Text(mins, fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted)
    }
}
