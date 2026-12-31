package uk.tomlowndes.capture

import android.content.Context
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import java.time.ZoneId

private const val WL_PREFS = "worklog_deck"
private const val WL_LAST_TASK = "last_task"

/** "2h 05m" or "35m" for a day's logged time. */
internal fun worklogHours(ms: Long): String {
    val mins = (ms / 60_000).coerceAtLeast(0)
    return if (mins >= 60) "%dh %02dm".format(mins / 60, mins % 60) else "${mins}m"
}

/**
 * The Worklog card on the Deck, above Up next (worklog-deck-card-v2). While a timer runs it shows the task and the live
 * time with Stop. Otherwise it's slim: today's hours and a Start for the task you last started. Tap it for the task
 * list, where you can add a task, start one, or mark one done (with Undo).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorklogDeckCard(snack: SnackbarHostState) {
    val ctx = LocalContext.current
    val secrets = remember { SecretStore(ctx) }
    val scope = rememberCoroutineScope()
    var setup by remember { mutableStateOf(false) }
    var configured by remember { mutableStateOf(secrets.worklogClient() != null) }
    var running by remember { mutableStateOf<WorklogRunning?>(null) }
    var today by remember { mutableStateOf<Long?>(null) }
    var tasks by remember { mutableStateOf<List<WorklogTask>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var lastSynced by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val prefs = remember { ctx.getSharedPreferences(WL_PREFS, Context.MODE_PRIVATE) }
    var lastTask by remember { mutableStateOf(prefs.getLong(WL_LAST_TASK, 0L)) }

    fun rememberLast(id: Long) { prefs.edit().putLong(WL_LAST_TASK, id).apply(); lastTask = id }

    // Poll Worklog every 30 seconds while the Deck is open.
    LaunchedEffect(configured) {
        val c = secrets.worklogClient() ?: return@LaunchedEffect
        while (true) {
            val startOfDay = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val r = runCatching {
                withContext(Dispatchers.IO) {
                    val now = System.currentTimeMillis()
                    Triple(c.running(), c.loggedMs(startOfDay, now), c.tasks())
                }
            }
            r.onSuccess { (run, ms, list) ->
                running = run; today = ms; tasks = list; error = null
                lastSynced = java.text.SimpleDateFormat("HH:mm", java.util.Locale.UK).format(java.util.Date())
            }.onFailure { error = it.message ?: "Worklog unreachable" }
            delay(30_000)
        }
    }
    // Tick the live time once a second while a timer runs.
    val isRunning = running != null
    LaunchedEffect(isRunning) { while (isRunning) { nowMs = System.currentTimeMillis(); delay(1_000) } }

    fun reload() {
        val c = secrets.worklogClient() ?: return
        scope.launch {
            val startOfDay = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            runCatching {
                withContext(Dispatchers.IO) {
                    val now = System.currentTimeMillis()
                    Triple(c.running(), c.loggedMs(startOfDay, now), c.tasks())
                }
            }.onSuccess { (run, ms, list) -> running = run; today = ms; tasks = list; error = null }
                .onFailure { error = it.message ?: "Worklog unreachable" }
        }
    }

    fun act(block: (WorklogClient) -> Unit) {
        val c = secrets.worklogClient() ?: return
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { block(c) } }
                .onFailure { snack.showSnackbar(it.message ?: "Worklog unreachable") }
            reload()
        }
    }

    if (!configured) {
        // Before it's set up, one line.
        Row(
            Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(14.dp)).background(Surface1)
                .border(1.dp, Outline, RoundedCornerShape(14.dp)).clickable { setup = true }.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) { Text("⏱ Set up Worklog", fontSize = TextBody, color = Primary) }
    } else {
        val r = running
        val title: String = r?.let { run -> tasks?.firstOrNull { it.id == run.taskId }?.title ?: "Running task" } ?: ""
        val last = tasks?.firstOrNull { it.id == lastTask }
        if (error != null && tasks == null) {
            // Unreachable and nothing to show yet: one muted line.
            Text("⏱ Worklog unreachable · last synced ${lastSynced.ifBlank { "—" }}", fontSize = TextCaption, color = Warn,
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).clickable { reload() })
        } else if (r != null) {
            Column(
                Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(16.dp))
                    .background(Green.copy(alpha = 0.08f)).border(1.dp, Green.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                    .clickable { sheet = true }.padding(14.dp)
            ) {
                Text("WORKLOG · RUNNING", fontSize = TextCaption, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp, color = Green)
                Text(worklogElapsed(r.startTs, nowMs), fontSize = TitleSize, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = Green)
                Text(title, fontSize = TextCaption, color = Muted, maxLines = 1)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Today ${worklogHours(today ?: 0L)}", fontSize = TextCaption, color = Muted, modifier = Modifier.weight(1f))
                    Text("■ Stop", fontSize = TextSmall, fontWeight = FontWeight.Bold, color = OnPrimary,
                        modifier = Modifier.clip(CircleShape).background(Warn).clickable { act { it.stop() } }.padding(horizontal = 14.dp, vertical = 7.dp))
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(14.dp)).background(Surface1)
                    .border(1.dp, Outline, RoundedCornerShape(14.dp)).clickable { sheet = true }.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text("WORKLOG", fontSize = TextCaption, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp, color = Muted)
                    Text(last?.title ?: "Tap for tasks", fontSize = TextSmall, color = TextMain, maxLines = 1)
                }
                Text("Today ${worklogHours(today ?: 0L)}", fontSize = TextCaption, color = Muted)
                if (last != null) Text("▶ Start", fontSize = TextCaption, fontWeight = FontWeight.Bold, color = OnPrimary,
                    modifier = Modifier.clip(CircleShape).background(Primary).clickable { rememberLast(last.id); act { it.start(last.id) } }.padding(horizontal = 12.dp, vertical = 6.dp))
            }
        }
    }

    if (setup) {
        WorklogSetupDialog(onDismiss = { setup = false }, onChanged = { configured = secrets.worklogClient() != null; reload() })
    }

    if (sheet) ModalBottomSheet(onDismissRequest = { sheet = false }, containerColor = Surface1) {
        if (adding) WorklogAddTask(snack, onDone = { adding = false; reload() }, onBack = { adding = false }, onRemember = { rememberLast(it) })
        else Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text("Worklog tasks", fontSize = TextTitle, fontWeight = FontWeight.Bold)
            Text("＋ Add task", fontSize = TextBody, color = Primary, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, Primary, RoundedCornerShape(14.dp))
                    .clickable { adding = true }.padding(12.dp))
            val list = tasks.orEmpty()
            if (list.isEmpty()) Text("No open tasks.", fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 12.dp))
            list.forEach { t ->
                val isRun = running?.taskId == t.id
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(14.dp)).background(Surface2).padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(t.title, fontSize = TextBody, color = TextMain, maxLines = 1)
                        if (t.client.isNotBlank()) Text(t.client, fontSize = TextCaption, color = Muted, maxLines = 1)
                    }
                    if (isRun) Text("■ Stop", fontSize = TextCaption, fontWeight = FontWeight.Bold, color = OnPrimary,
                        modifier = Modifier.clip(CircleShape).background(Warn).clickable { act { it.stop() } }.padding(horizontal = 10.dp, vertical = 6.dp))
                    else Text("▶", fontSize = TextBody, color = OnPrimary,
                        modifier = Modifier.clip(CircleShape).background(Primary).clickable { rememberLast(t.id); act { it.start(t.id) } }.padding(horizontal = 12.dp, vertical = 6.dp))
                    Text("Done", fontSize = TextCaption, color = Muted, modifier = Modifier.clip(CircleShape).border(1.dp, Outline, CircleShape).clickable {
                        // Done keeps the hours. Undo puts the task back to the status it had.
                        val prev = t.status
                        act { it.setStatus(t.id, "done") }
                        scope.launch {
                            val res = snack.showSnackbar("${t.title} marked done", actionLabel = "Undo")
                            if (res == SnackbarResult.ActionPerformed) act { it.setStatus(t.id, prev) }
                        }
                    }.padding(horizontal = 10.dp, vertical = 5.dp))
                }
            }
            Text("Only open tasks show. Done keeps the hours.", fontSize = TextCaption, color = Muted, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

/** Add a Worklog task: a name, a client (or none), then add it, or add it and start it. */
@Composable
private fun WorklogAddTask(snack: SnackbarHostState, onDone: () -> Unit, onBack: () -> Unit, onRemember: (Long) -> Unit) {
    val ctx = LocalContext.current
    val secrets = remember { SecretStore(ctx) }
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var clients by remember { mutableStateOf<List<WorklogClientOption>?>(null) }
    var pickedClient by remember { mutableStateOf<Long?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val c = secrets.worklogClient() ?: return@LaunchedEffect
        runCatching { withContext(Dispatchers.IO) { c.clients() } }.onSuccess { clients = it }
            .onFailure { snack.showSnackbar(it.message ?: "Worklog unreachable") }
    }
    fun add(start: Boolean) {
        val c = secrets.worklogClient() ?: return
        busy = true
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val id = c.createTask(name.trim(), pickedClient)
                    if (start) c.start(id)
                    id
                }
            }.onSuccess { id -> if (start) onRemember(id); onDone() }
                .onFailure { snack.showSnackbar(it.message ?: "Worklog unreachable") }
            busy = false
        }
    }
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
        Text("Add a Worklog task", fontSize = TextTitle, fontWeight = FontWeight.Bold)
        OutlinedTextField(name, { name = it }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), singleLine = true,
            label = { Text("Task name") }, shape = RoundedCornerShape(16.dp))
        Text("Client", fontSize = TextCaption, color = Muted, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
        Text("No client", fontSize = TextBody, color = if (pickedClient == null) Primary else TextMain,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Surface2).clickable { pickedClient = null }.padding(12.dp))
        clients.orEmpty().forEach { c ->
            Text(c.name, fontSize = TextBody, color = if (pickedClient == c.id) Primary else TextMain,
                modifier = Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Surface2).clickable { pickedClient = c.id }.padding(12.dp))
        }
        val can = name.isNotBlank() && !busy
        Text("Add and start", fontSize = TextBody, fontWeight = FontWeight.Bold, color = OnPrimary, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 16.dp).fillMaxWidth().clip(CircleShape).background(if (can) Primary else Primary.copy(alpha = 0.35f))
                .clickable(enabled = can) { add(true) }.padding(vertical = 12.dp))
        Text("Add only", fontSize = TextBody, color = TextMain, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp).fillMaxWidth().clip(CircleShape).background(Surface2).clickable(enabled = can) { add(false) }.padding(vertical = 12.dp))
        Text("Back", fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 8.dp).clickable { onBack() })
    }
}
