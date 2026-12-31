package uk.tomlowndes.capture

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** h:mm:ss or mm:ss for a running timer that started at [startTs] (epoch ms), as of [nowMs]. */
internal fun worklogElapsed(startTs: Long, nowMs: Long): String {
    val secs = ((nowMs - startTs) / 1000).coerceAtLeast(0)
    return if (secs >= 3600) "%d:%02d:%02d".format(secs / 3600, (secs % 3600) / 60, secs % 60)
    else "%02d:%02d".format(secs / 60, secs % 60)
}

/** The ▶ on a linked task row. Shows ▶ when stopped; when running, the live time, and tapping it stops. */
@Composable
internal fun WorklogPlay(running: Boolean, startTs: Long, enabled: Boolean, onClick: () -> Unit) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running, startTs) {
        while (running) { nowMs = System.currentTimeMillis(); delay(1_000) }
    }
    if (running) {
        Text(
            worklogElapsed(startTs, nowMs), color = OnPrimary, fontSize = TextBody, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace,
            modifier = Modifier.clip(CircleShape).background(Warn).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)
        )
    } else {
        Text(
            "▶", fontSize = TextBody, color = if (enabled) Primary else Muted,
            modifier = Modifier.clip(CircleShape).background(if (enabled) PrimaryTint else Surface2)
                .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

/**
 * The address and API key for Worklog. Tests the connection before saving, so a wrong key and an unreachable
 * server give different messages. [onChanged] runs after a save or a removal.
 */
@Composable
internal fun WorklogSetupDialog(onDismiss: () -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val secrets = remember { SecretStore(ctx) }
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(secrets.worklogUrl ?: "") }
    var token by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val saved = secrets.worklogClient() != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Worklog") },
        text = {
            Column {
                OutlinedTextField(url, { url = it }, label = { Text("Address, e.g. nas:3000 or worklog.example.com") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(token, { token = it }, label = { Text(if (saved) "API key (leave blank to keep)" else "API key") }, singleLine = true, modifier = Modifier.padding(top = 8.dp))
                message?.let { Text(it, color = if (it == "Connected") Green else Warn, fontSize = TextCaption, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            Text(if (checking) "Checking…" else "Save", color = Primary, modifier = Modifier.clickable(enabled = !checking) {
                checking = true
                message = null
                scope.launch {
                    val key = token.ifBlank { secrets.worklogToken.orEmpty() }
                    val result = withContext(Dispatchers.IO) {
                        if (WorklogClient.parse(url) == null) "Check the Worklog address, e.g. nas:3000"
                        else if (key.isBlank()) "Paste the API key"
                        else WorklogClient(url, key).test()
                    }
                    checking = false
                    if (result == "Connected") {
                        secrets.worklogUrl = url.trim()
                        if (token.isNotBlank()) secrets.worklogToken = token
                        onChanged()
                        onDismiss()
                    } else message = result
                }
            })
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (saved) Text("Remove", color = Warn, modifier = Modifier.clickable {
                    secrets.worklogUrl = null
                    secrets.worklogToken = null
                    onChanged()
                    onDismiss()
                })
                Text("Cancel", color = Muted, modifier = Modifier.clickable { onDismiss() })
            }
        }
    )
}

/**
 * The Worklog section of the Edit task sheet. Not linked: pick a Worklog task. Linked: the live timer, with a
 * Start or Stop button (states C and D of worklog-edit-task-v2). [onLink] gets the chosen Worklog task id, or null
 * to unlink.
 */
@Composable
internal fun WorklogRow(linkId: Long?, onLink: (Long?) -> Unit) {
    val ctx = LocalContext.current
    val secrets = remember { SecretStore(ctx) }
    val scope = rememberCoroutineScope()
    var client by remember { mutableStateOf(secrets.worklogClient()) }
    var picking by remember { mutableStateOf(false) }
    var setup by remember { mutableStateOf(false) }
    var tasks by remember { mutableStateOf<List<WorklogTask>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf<WorklogRunning?>(null) }
    var busy by remember { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // The picker's task list, loaded when it opens.
    LaunchedEffect(picking) {
        val c = client ?: return@LaunchedEffect
        if (!picking || tasks != null) return@LaunchedEffect
        runCatching { withContext(Dispatchers.IO) { c.tasks() } }
            .onSuccess { tasks = it; error = null }
            .onFailure { error = it.message ?: "Worklog unreachable" }
    }

    // While linked, check the running timer every 30 seconds, and tick the clock every second when it runs.
    LaunchedEffect(client, linkId) {
        val c = client ?: return@LaunchedEffect
        if (linkId == null) return@LaunchedEffect
        while (true) {
            val r = runCatching { withContext(Dispatchers.IO) { c.running() } }
            running = r.getOrNull()
            if (r.isSuccess) error = null else error = r.exceptionOrNull()?.message ?: "Worklog unreachable"
            delay(30_000)
        }
    }
    // The open Worklog tasks, checked while linked. A linked task that's no longer open was marked done (or removed) in
    // Worklog, so the row says so and offers Unlink instead of the timer.
    var openIds by remember { mutableStateOf<Set<Long>?>(null) }
    LaunchedEffect(client, linkId) {
        val c = client ?: return@LaunchedEffect
        if (linkId == null) return@LaunchedEffect
        runCatching { withContext(Dispatchers.IO) { c.tasks() } }.onSuccess { openIds = it.map { t -> t.id }.toSet() }
    }
    val ids = openIds
    val gone = linkId != null && ids != null && linkId !in ids
    val isRunning = linkId != null && running?.taskId == linkId
    LaunchedEffect(isRunning) {
        while (isRunning) { nowMs = System.currentTimeMillis(); delay(1_000) }
    }

    fun toggle() {
        val c = client ?: return
        val id = linkId ?: return
        busy = true
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    if (isRunning) c.stop() else c.start(id)
                    c.running()
                }
            }.onSuccess { running = it; error = null }
                .onFailure { error = it.message ?: "Worklog unreachable" }
            busy = false
        }
    }

    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Text("WORKLOG", fontSize = TextCaption, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp, color = Muted, modifier = Modifier.padding(bottom = 6.dp))
        if (client == null) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).clickable { setup = true }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("⏱", fontSize = TextTitle, color = Muted, modifier = Modifier.width(30.dp))
                Text("Set up Worklog", fontSize = TextBody, color = TextMain)
            }
        } else if (linkId != null) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("⏱", fontSize = TextTitle, color = Green, modifier = Modifier.width(30.dp))
                    Text("Linked to Worklog", fontSize = TextBody, color = TextMain, modifier = Modifier.weight(1f))
                    Text("Change", color = Primary, fontSize = TextSmall, modifier = Modifier.clickable { tasks = null; picking = true })
                    Text("Unlink", color = Warn, fontSize = TextSmall, modifier = Modifier.clickable { onLink(null) })
                }
                if (gone) {
                    Text("This Worklog task is done. Its hours are kept in Worklog.", color = Warn, fontSize = TextCaption, modifier = Modifier.padding(top = 8.dp))
                    Text("Unlink", color = Primary, fontSize = TextSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp).clickable { onLink(null) })
                } else {
                val r = running
                if (isRunning && r != null) {
                    Text(worklogElapsed(r.startTs, nowMs), color = Green, fontSize = TextNumber, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 6.dp))
                }
                val label = when {
                    busy -> "…"
                    isRunning -> "Stop timer"
                    else -> "Start timer"
                }
                Text(
                    label, fontSize = TextBody, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    color = OnPrimary,
                    modifier = Modifier.padding(top = 10.dp).fillMaxWidth().clip(CircleShape)
                        .background(if (isRunning) Warn else if (error == null) Primary else Primary.copy(alpha = 0.35f))
                        .clickable(enabled = error == null && !busy) { toggle() }.padding(vertical = 12.dp)
                )
                error?.let { Text(it, color = Warn, fontSize = TextCaption, modifier = Modifier.padding(top = 8.dp)) }
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).clickable { picking = !picking }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("⏱", fontSize = TextTitle, color = Muted, modifier = Modifier.width(30.dp))
                Text("Track in Worklog", fontSize = TextBody, color = TextMain, modifier = Modifier.weight(1f))
                Text("Not linked", fontSize = TextCaption, color = Muted)
            }
        }
        if (picking && client != null) {
            val list = tasks
            when {
                error != null -> Text(error!!, color = Warn, fontSize = TextCaption, modifier = Modifier.padding(top = 8.dp))
                list == null -> Text("Loading Worklog tasks…", color = Muted, fontSize = TextCaption, modifier = Modifier.padding(top = 8.dp))
                list.isEmpty() -> Text("No open Worklog tasks.", color = Muted, fontSize = TextCaption, modifier = Modifier.padding(top = 8.dp))
                else -> list.forEach { w ->
                    Column(
                        Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).background(Surface2)
                            .clickable { onLink(w.id); picking = false }.padding(12.dp)
                    ) {
                        Text(w.title, fontSize = TextBody, color = TextMain)
                        if (w.client.isNotBlank()) Text(w.client, fontSize = TextCaption, color = Muted)
                    }
                }
            }
        }
    }

    if (setup) {
        WorklogSetupDialog(onDismiss = { setup = false }, onChanged = { client = secrets.worklogClient(); tasks = null; error = null })
    }
}
