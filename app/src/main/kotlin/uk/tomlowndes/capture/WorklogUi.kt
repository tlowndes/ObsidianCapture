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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The ▶ on a linked task row. Shows ▶ when stopped; when running, the live time, and tapping it stops. */
@Composable
internal fun WorklogPlay(running: Boolean, startTs: Long, enabled: Boolean, onClick: () -> Unit) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running, startTs) {
        while (running) { nowMs = System.currentTimeMillis(); delay(1_000) }
    }
    if (running) {
        val secs = ((nowMs - startTs) / 1000).coerceAtLeast(0)
        val label = if (secs >= 3600) "%d:%02d:%02d".format(secs / 3600, (secs % 3600) / 60, secs % 60) else "%02d:%02d".format(secs / 60, secs % 60)
        Text(
            label, color = OnPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace,
            modifier = Modifier.clip(CircleShape).background(Warn).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)
        )
    } else {
        Text(
            "▶", fontSize = 16.sp, color = if (enabled) Primary else Muted,
            modifier = Modifier.clip(CircleShape).background(if (enabled) PrimaryTint else Surface2)
                .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

/**
 * The Worklog row on the Edit task sheet. Shows the link, lets you pick a Worklog task, and sets the address and
 * token when they aren't set yet. [onLink] gets the chosen Worklog task id, or null to unlink.
 */
@Composable
internal fun WorklogRow(linkId: Long?, onLink: (Long?) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val secrets = remember { SecretStore(ctx) }
    var client by remember { mutableStateOf(secrets.worklogClient()) }
    var picking by remember { mutableStateOf(false) }
    var setup by remember { mutableStateOf(false) }
    var tasks by remember { mutableStateOf<List<WorklogTask>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(picking) {
        val c = client ?: return@LaunchedEffect
        if (!picking || tasks != null) return@LaunchedEffect
        runCatching { withContext(Dispatchers.IO) { c.tasks() } }
            .onSuccess { tasks = it; error = null }
            .onFailure { error = it.message ?: "Worklog unreachable" }
    }

    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Text("WORKLOG", fontSize = 12.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp, color = Muted, modifier = Modifier.padding(bottom = 6.dp))
        if (client == null) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).clickable { setup = true }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("⏱", fontSize = 17.sp, color = Muted, modifier = Modifier.width(30.dp))
                Text("Set up Worklog", fontSize = 14.5.sp, color = TextMain, modifier = Modifier.padding(end = 8.dp))
            }
        } else if (linkId != null) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("⏱", fontSize = 17.sp, color = Green, modifier = Modifier.width(30.dp))
                Text("Linked to Worklog", fontSize = 14.5.sp, color = TextMain, modifier = Modifier.weight(1f))
                Text("Change", color = Primary, fontSize = 13.sp, modifier = Modifier.clickable { tasks = null; picking = true })
                Text("Unlink", color = Warn, fontSize = 13.sp, modifier = Modifier.clickable { onLink(null) })
            }
        } else {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2).clickable { picking = !picking }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("⏱", fontSize = 17.sp, color = Muted, modifier = Modifier.width(30.dp))
                Text("Track in Worklog", fontSize = 14.5.sp, color = TextMain, modifier = Modifier.weight(1f))
                Text("Not linked", fontSize = 12.sp, color = Muted)
            }
        }
        if (picking && client != null) {
            val list = tasks
            when {
                error != null -> Text(error!!, color = Warn, fontSize = 12.5.sp, modifier = Modifier.padding(top = 8.dp))
                list == null -> Text("Loading Worklog tasks…", color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 8.dp))
                list.isEmpty() -> Text("No open Worklog tasks.", color = Muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 8.dp))
                else -> list.forEach { w ->
                    Column(
                        Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).background(Surface2)
                            .clickable { onLink(w.id); picking = false }.padding(12.dp)
                    ) {
                        Text(w.title, fontSize = 14.sp, color = TextMain)
                        if (w.client.isNotBlank()) Text(w.client, fontSize = 12.sp, color = Muted)
                    }
                }
            }
        }
    }

    if (setup) {
        var url by remember { mutableStateOf(secrets.worklogUrl ?: "") }
        var token by remember { mutableStateOf("") }
        var checking by remember { mutableStateOf(false) }
        var setupError by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        AlertDialog(
            onDismissRequest = { setup = false },
            title = { Text("Worklog") },
            text = {
                Column {
                    OutlinedTextField(url, { url = it }, label = { Text("Address, e.g. nas:3000") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    OutlinedTextField(token, { token = it }, label = { Text("API token") }, singleLine = true, modifier = Modifier.padding(top = 8.dp))
                    setupError?.let { Text(it, color = Warn, fontSize = 12.5.sp, modifier = Modifier.padding(top = 8.dp)) }
                }
            },
            confirmButton = {
                Text(if (checking) "Checking…" else "Save", color = Primary, modifier = Modifier.clickable(enabled = !checking) {
                    // Test first: save only when Worklog answers with this key. The message says which part failed.
                    checking = true
                    setupError = null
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
                            client = secrets.worklogClient()
                            tasks = null
                            setup = false
                        } else setupError = result
                    }
                })
            },
            dismissButton = { Text("Cancel", color = Muted, modifier = Modifier.clickable { setup = false }) }
        )
    }
}
