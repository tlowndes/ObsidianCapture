package uk.tomlowndes.capture

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val HM = DateTimeFormatter.ofPattern("HH:mm")

private enum class DidMode { PASS, FLOW, LOG }

/**
 * Did I? (hangar-phase1): a "Cleared to leave" pass you fill in one question at a time. Each yes stamps the
 * pass with the time in the vault, with Undo; the log answers "did I actually do it?" later.
 */
@Composable
fun DidIScreen(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var status by remember { mutableStateOf<List<DidStatus>>(emptyList()) }
    var stamps by remember { mutableStateOf<List<DidStamp>>(emptyList()) }
    var mode by remember { mutableStateOf(DidMode.PASS) }
    var skipped by remember { mutableStateOf(setOf<String>()) }
    var adding by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    /** Home Did I? (hangar-phase4): what the house says, when checks are linked to it. */
    var live by remember { mutableStateOf<Map<String, HaState>?>(null) }
    var linking by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    val today = LocalDate.now()

    LaunchedEffect(vault, reload) {
        val uri = vault ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching { val v = appVault(ctx, uri); DidI.today(v, today) to DidI.loadStamps(v, today) }
        }.onSuccess { status = it.first; stamps = it.second }.onFailure { snack.showSnackbar("Couldn't read Did I?: ${it.message}") }
    }
    // Ask the house about linked checks; anything that came true today is logged as an auto stamp.
    LaunchedEffect(vault, reload, status.count { it.check.link != null }) {
        val uri = vault ?: return@LaunchedEffect
        if (status.none { it.check.link != null }) return@LaunchedEffect
        HomeHouse.keep(ctx, true)
        val r = withContext(Dispatchers.IO) { runCatching { HomeHouse.check(ctx, appVault(ctx, uri), alert = false) } }
        r.onFailure { snack.showSnackbar(it.message ?: "Can't reach Home Assistant") }
        r.getOrNull()?.let { l -> live = l.states; if (l.added.isNotEmpty()) reload++ }
    }
    BackHandler { if (mode != DidMode.PASS) mode = DidMode.PASS else onBack() }

    fun yes(c: DidCheck) {
        val uri = vault ?: return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            val s = withContext(Dispatchers.IO) { runCatching { DidI.stamp(appVault(ctx, uri), c.name) } }
                .getOrElse { snack.showSnackbar("Couldn't save: ${it.message}"); return@launch }
            status = status.map { if (it.check == c) it.copy(at = s.time) else it }
            stamps = stamps + s
            DidWidgets.changed(ctx)
            val r = snack.showSnackbar("${c.name} logged at ${s.time.format(HM)}", actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) {
                withContext(Dispatchers.IO) { runCatching { DidI.undo(appVault(ctx, uri), today, s) } }
                reload++
                DidWidgets.changed(ctx)
            }
        }
    }

    val open = status.filter { it.at == null && it.check.name !in skipped }
    // The flow ends on its own once every check is stamped or skipped.
    LaunchedEffect(mode, open.isEmpty()) { if (mode == DidMode.FLOW && open.isEmpty()) { mode = DidMode.PASS; skipped = emptySet() } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        PageHead(
            if (mode == DidMode.LOG) "Today's log" else "Did I?", { if (mode != DidMode.PASS) mode = DidMode.PASS else onBack() },
            sub = if (mode == DidMode.PASS && status.isNotEmpty()) DidI.progress(status) else null, back = if (mode == DidMode.PASS) LocalBackTo.current else "Did I?",
        ) { if (mode == DidMode.PASS) HeadAction("Log") { mode = DidMode.LOG } }
        when {
            vault == null -> NoVault()
            mode == DidMode.FLOW -> open.firstOrNull()?.let { s ->
                Flow(s, done = status.count { it.at != null }, total = status.size,
                    onSkip = { skipped = skipped + s.check.name }, onYes = { yes(s.check) })
            }
            mode == DidMode.LOG -> Log(stamps)
            else -> {
                if (status.isEmpty()) EmptyState("No checks yet", "Add the things you go back to check, like the door or your meds.")
                status.forEach { CheckRow(it, live) { yes(it.check) } }
                val left = status.count { it.at == null }
                if (left > 0) WideButton("Start checks · $left left", Modifier.padding(top = 14.dp)) { skipped = emptySet(); mode = DidMode.FLOW }
                else if (status.isNotEmpty()) Text("Cleared. Every check is stamped for today.", color = Green, fontSize = TextSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                AddLink("＋ Add a check", Modifier.padding(top = 6.dp)) { adding = true }
                AddLink("🏠 Link to the house") { if (HaApi.setup(ctx) == null) connecting = true else linking = true }
                val tile = status.map { it.check.name }
                if (tile.isNotEmpty()) {
                    val cur = tile.firstOrNull { it.equals(prefs.didTile, true) } ?: tile.first()
                    AddLink("Quick tile: $cur") { prefs.didTile = tile[(tile.indexOf(cur) + 1) % tile.size]; reload++ }
                }
                PageNote("Checks live in ${DidI.CHECKS}, and each day's log in ${DidI.LOG_DIR}. Linked checks are answered by Home Assistant and logged as auto.")
            }
        }
    }

    if (connecting) AlertDialog(
        onDismissRequest = { connecting = false },
        confirmButton = {},
        text = { HaSetup(prefs, null, onSaved = { connecting = false; linking = true }, onCancel = { connecting = false }) },
    )
    if (linking) LinkDialog(status.map { it.check }, prefs, onDismiss = { linking = false }) { name, link ->
        val uri = vault ?: return@LinkDialog
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { DidI.saveLink(appVault(ctx, uri), name, link) } }
                .onSuccess { snack.showSnackbar(if (link == null) "$name unlinked" else "$name answered by ${link.entity}") }
                .onFailure { snack.showSnackbar("Couldn't save: ${it.message}") }
            reload++
        }
    }
    if (adding) AddCheckDialog(onDismiss = { adding = false }) { c ->
        adding = false
        val uri = vault ?: return@AddCheckDialog
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { DidI.saveCheck(appVault(ctx, uri), c) } }.onFailure { snack.showSnackbar("Couldn't save: ${it.message}") }
            reload++
            DidWidgets.changed(ctx)
        }
    }
}

/** One check: when it was done, or not yet, with the house's own answer when it's linked. Tapping an open one stamps it. */
@Composable
private fun CheckRow(s: DidStatus, live: Map<String, HaState>?, onStamp: () -> Unit) {
    val link = s.check.link
    val st = link?.let { live?.get(it.entity) }
    val house = link?.let { HomeDidI.answer(it, st) }
    // The house's live answer under a linked check: "🏠 Locked", "🏠 1400 W · not done".
    val said = if (link == null) null else "🏠 " + (if (live == null) "asking the house…" else HomeDidI.words(st) + if (house == false) " · not done" else "")
    LineRow("${s.check.emoji}  ${s.check.name}", listOfNotNull(s.at?.let { "Done today at ${it.format(HM)}" } ?: if (house == true) "The house says yes" else "Not yet", said).joinToString(" · "),
        subColour = if (house == false) Warn else Muted, onClick = if (s.at == null) onStamp else null,
        lead = { TickBox(s.at != null, { if (s.at == null) onStamp() }) })
}

/** One question, full width, with Skip and Yes. */
@Composable
private fun Flow(s: DidStatus, done: Int, total: Int, onSkip: () -> Unit, onYes: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(total) { i -> Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(if (i < done) Green else Outline)) }
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(s.check.emoji, fontSize = TextBig)
            Text(s.check.question, fontSize = TitleSize, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text("Look at it now, then tap.", color = Muted, fontSize = TextBody)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WideButton("Skip", Modifier.weight(1f), primary = false, onClick = onSkip)
            WideButton("Yes, done", Modifier.weight(1f), onClick = onYes)
        }
    }
}

@Composable
private fun Log(stamps: List<DidStamp>) {
    if (stamps.isEmpty()) { EmptyState("Nothing logged yet today"); return }
    Text("Yes, you did. " + LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)), color = Muted, fontSize = TextSmall, modifier = Modifier.padding(bottom = 6.dp))
    stamps.sortedByDescending { it.time }.forEach { s ->
        LineRow(s.name, trailing = { Text(s.time.format(HM), color = Muted, fontSize = TextLink) })
    }
}

@Composable
private fun AddCheckDialog(onDismiss: () -> Unit, onAdd: (DidCheck) -> Unit) {
    var emoji by remember { mutableStateOf("✓") }
    var name by remember { mutableStateOf("") }
    var question by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Surface1,
        title = { Text("Add a check") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(emoji, { emoji = it.take(4) }, singleLine = true, colors = fieldColors(), modifier = Modifier.weight(0.3f))
                    OutlinedTextField(name, { name = it.replace("·", "") }, singleLine = true, colors = fieldColors(), placeholder = { Text("Name, e.g. Plugs") }, modifier = Modifier.weight(0.7f))
                }
                OutlinedTextField(question, { question = it.replace("·", "") }, singleLine = true, colors = fieldColors(), placeholder = { Text("Question (optional)") })
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                val n = name.trim()
                val e = emoji.trim().ifEmpty { "✓" }
                onAdd(if (question.isBlank()) DidCheck(e, n) else DidCheck(e, n, question.trim()))
            }) { Text("Add", color = Primary) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted) } }
    )
}

/** Home Did I? setup: link each check to a Home Assistant entity and what "done" means, and say who's home. */
@Composable
private fun LinkDialog(checks: List<DidCheck>, prefs: AppPrefs, onDismiss: () -> Unit, onSave: (String, HaLink?) -> Unit) {
    val ctx = LocalContext.current
    var states by remember { mutableStateOf<Map<String, HaState>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var check by remember { mutableStateOf<DidCheck?>(null) }
    var query by remember { mutableStateOf("") }
    var entity by remember { mutableStateOf<HaState?>(null) }
    var op by remember { mutableStateOf(HaLink.Op.EQ) }
    var value by remember { mutableStateOf("") }
    var person by remember { mutableStateOf(prefs.haPerson) }
    LaunchedEffect(Unit) {
        val s = HaApi.setup(ctx) ?: run { error = "Connect Home Assistant first"; return@LaunchedEffect }
        withContext(Dispatchers.IO) { runCatching { HaApi.states(s) } }.onSuccess { states = it }.onFailure { error = it.message ?: "Can't reach Home Assistant" }
    }
    fun pickCheck(c: DidCheck) {
        check = c; query = ""
        entity = c.link?.let { l -> states?.get(l.entity) ?: HaState(l.entity, "") }
        op = c.link?.op ?: HaLink.Op.EQ; value = c.link?.value.orEmpty()
    }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Surface1,
        title = { Text(check?.let { "${it.emoji} ${it.name}" } ?: "Link to the house") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val all = states
                val c = check
                when {
                    error != null -> Text(error!!, color = Muted, fontSize = TextSmall)
                    all == null -> Text("Asking Home Assistant…", color = Muted, fontSize = TextSmall)
                    c == null -> {
                        Text("Pick a check to link.", color = Muted, fontSize = TextSmall)
                        checks.forEach { k ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Surface2).clickable { pickCheck(k) }.padding(12.dp)) {
                                Text("${k.emoji} ${k.name}", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Text(k.link?.entity ?: "not linked", color = Muted, fontSize = TextCaption, maxLines = 1)
                            }
                        }
                        val people = HomeDidI.people(all)
                        if (people.isNotEmpty()) {
                            Text("You've left home when this isn't \"home\"", color = Muted, fontSize = TextCaption, modifier = Modifier.padding(top = 6.dp))
                            FlowRowChips(people.map { it.entity }, person) { person = if (person == it) "" else it; prefs.haPerson = person }
                        }
                    }
                    entity == null -> {
                        OutlinedTextField(query, { query = it }, singleLine = true, colors = fieldColors(), placeholder = { Text("Search, e.g. door or hob") })
                        HomeDidI.linkable(all, query).take(30).forEach { e ->
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Surface2)
                                .clickable { entity = e; HomeDidI.suggest(e).let { s -> op = s.op; value = s.value } }.padding(10.dp)) {
                                Text(e.name ?: e.entity, fontWeight = FontWeight.SemiBold, fontSize = TextBody)
                                Text("${e.entity} · ${HomeDidI.words(e)}", color = Muted, fontSize = TextCaption, maxLines = 1)
                            }
                        }
                    }
                    else -> {
                        val e = entity!!
                        Text(e.name ?: e.entity, fontWeight = FontWeight.SemiBold)
                        Text("${e.entity} · now ${HomeDidI.words(states?.get(e.entity))}", color = Muted, fontSize = TextCaption)
                        Text("Done when it", color = Muted, fontSize = TextCaption)
                        FlowRowChips(HaLink.Op.values().map { it.words }, op.words) { w -> op = HaLink.Op.values().first { it.words == w } }
                        OutlinedTextField(value, { value = it.replace("·", "") }, singleLine = true, colors = fieldColors(), placeholder = { Text("locked, off, 5…") })
                        val test = HaLink(e.entity, op, value.trim())
                        HomeDidI.answer(test, states?.get(e.entity))?.let { Text(if (it) "Right now: done ✓" else "Right now: not done", color = if (it) Green else Amber, fontSize = TextSmall) }
                    }
                }
            }
        },
        confirmButton = {
            val c = check
            val e = entity
            if (c != null && e != null) TextButton(enabled = value.isNotBlank(), onClick = { onSave(c.name, HaLink(e.entity, op, value.trim())); onDismiss() }) { Text("Link", color = Primary) }
            else TextButton(onClick = onDismiss) { Text("Done", color = Primary) }
        },
        dismissButton = {
            val c = check
            when {
                c != null && entity != null -> TextButton(onClick = { entity = null }) { Text("Back", color = Muted) }
                c != null && c.link != null -> TextButton(onClick = { onSave(c.name, null); onDismiss() }) { Text("Unlink", color = Coral) }
                c != null -> TextButton(onClick = { check = null }) { Text("Back", color = Muted) }
                else -> {}
            }
        }
    )
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FlowRowChips(options: List<String>, selected: String, onPick: (String) -> Unit) =
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { o -> AppChip(o == selected, { onPick(o) }, { Text(o) }) }
    }
