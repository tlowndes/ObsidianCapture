package uk.tomlowndes.capture

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** A quest slip scanned with the phone's own camera, waiting for Receipt Quest to open and log it. */
object QuestInbox {
    var pending by mutableStateOf<LocalDate?>(null)
}

/** Printing the day's quest (receipt-quest-v1), on its own or under the Daily Slip. */
object QuestPrint {
    private fun draw(v: Vault, d: QuestDay): Bitmap = QuestRender.draw(d, ReceiptQuest.number(ReceiptQuest.loadLog(v), d.date))

    /** Today's quest and its slip when it should go under the Daily Slip: the tool is on, so is its switch, and it isn't printed yet. */
    suspend fun forSlip(ctx: Context, vault: Uri, today: LocalDate): Pair<QuestDay, Bitmap>? = withContext(Dispatchers.IO) {
        val prefs = AppPrefs(ctx)
        if (!prefs.questWithSlip || Hangar.parse(prefs.hangarTools)?.contains(HangarTool.RECEIPT_QUEST) != true) return@withContext null
        val v = appVault(ctx, vault)
        ReceiptQuest.forDay(v, today)?.takeIf { it.state == QuestState.PICKED }?.let { it to draw(v, it) }
    }

    suspend fun preview(ctx: Context, vault: Uri, d: QuestDay): Bitmap = withContext(Dispatchers.IO) { draw(appVault(ctx, vault), d) }

    suspend fun printed(ctx: Context, vault: Uri, d: QuestDay) = withContext(Dispatchers.IO) { ReceiptQuest.printed(appVault(ctx, vault), d) }

    /** Prints [d], then logs it. Throws with a plain message. */
    suspend fun print(ctx: Context, vault: Uri, d: QuestDay, status: (String) -> Unit) {
        val pr = SlipPrinter.saved(ctx) ?: error("Pick your printer in Daily Slip first")
        if (!SlipPrinter.bluetoothOn(ctx)) error("Bluetooth is off. Switch it on and try again")
        status("Connecting to ${pr.name}…")
        val slip = preview(ctx, vault, d)
        val job = withContext(Dispatchers.Default) { SlipRender.job(slip) }
        withContext(Dispatchers.IO) { SlipPrinter.print(ctx, pr, job) { pc -> status("Printing on ${pr.name} · $pc%") } }
        printed(ctx, vault, d)
    }
}

/**
 * Receipt Quest (receipt-quest-v1): today's side quest as it prints, with Print, Swap and Done, and the last few.
 * [scanned] comes from a `flightdeck://quest/<date>` link (the phone's own camera reading a slip).
 */
@Composable
fun ReceiptQuestScreen(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, scanned: LocalDate?, onScanHandled: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val today = LocalDate.now()
    var quest by remember { mutableStateOf<QuestDay?>(null) }
    var slip by remember { mutableStateOf<Bitmap?>(null) }
    var log by remember { mutableStateOf<List<QuestDay>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var withSlip by remember { mutableStateOf(prefs.questWithSlip) }
    var mine by remember { mutableStateOf("") }

    LaunchedEffect(vault, reload, today) {
        val uri = vault ?: return@LaunchedEffect
        runCatching {
            val (q, l) = withContext(Dispatchers.IO) { val v = appVault(ctx, uri); ReceiptQuest.forDay(v, today) to ReceiptQuest.loadLog(v) }
            slip = q?.let { QuestPrint.preview(ctx, uri, it) }
            quest = q
            log = l
        }.fold({ failed = null }, { failed = it.message ?: "Couldn't read your quests" })
        loaded = true
    }

    /** One vault change at a time, off the main thread, then a fresh look. */
    fun change(work: (Vault) -> Unit) {
        val uri = vault ?: return
        if (busy) return
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { work(appVault(ctx, uri)) } }.onFailure { snack.showSnackbar("Couldn't save it: ${it.message}") }
            busy = false
            reload++
        }
    }

    fun done(date: LocalDate) {
        val uri = vault ?: return
        scope.launch {
            val r = runCatching { withContext(Dispatchers.IO) { ReceiptQuest.done(appVault(ctx, uri), date) } }
                .getOrElse { snack.showSnackbar("Couldn't log it: ${it.message}"); return@launch }
            if (r == null) { snack.showSnackbar("No quest logged for ${Slip.shortDate(date)}"); return@launch }
            val (before, after) = r
            if (before == after) { snack.showSnackbar("Already done. Nice one"); return@launch }
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            status = null
            reload++
            if (snack.showSnackbar("Quest done", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed)
                change { ReceiptQuest.save(it, before) }
        }
    }

    LaunchedEffect(scanned, vault) {
        val d = scanned ?: return@LaunchedEffect
        if (vault == null) return@LaunchedEffect
        onScanHandled()
        done(d)
    }

    fun print() {
        val uri = vault ?: return
        val q = quest ?: return
        if (busy) return
        busy = true
        scope.launch {
            val r = runCatching { QuestPrint.print(ctx, uri, q) { status = it } }
            busy = false
            status = r.fold({ "Printed. Scan it when you've done it." }, { it.message ?: "Printing failed" })
            if (r.isFailure) snack.showSnackbar(status!!)
            reload++
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got ->
        if (got.values.all { it }) print() else status = "Flight Deck needs Nearby devices to reach the printer."
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Muted) }
            Text("Receipt Quest", fontSize = TextTitle, fontWeight = FontWeight.Bold, color = Paper, modifier = Modifier.weight(1f))
        }
        if (vault == null) { Text("Pick your vault in Settings first.", color = Muted, modifier = Modifier.padding(top = 12.dp)); return@Column }
        failed?.let { Text(it, color = Muted, modifier = Modifier.padding(start = 4.dp, top = 8.dp)); return@Column }
        if (!loaded) { Text("Loading…", color = Muted, modifier = Modifier.padding(start = 4.dp, top = 8.dp)); return@Column }
        val finished = ReceiptQuest.doneCount(log)
        Text(if (finished == 0) "One small side quest a day" else "$finished done so far", color = Muted, fontSize = TextSmall, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))

        val q = quest
        if (q == null) Text("No quests in the note. Add one below.", color = Muted, modifier = Modifier.padding(4.dp))
        else {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(Color.White).padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                slip?.let { Image(it.asImageBitmap(), "Today's quest: ${q.text}", Modifier.fillMaxWidth(0.86f), contentScale = ContentScale.FillWidth) }
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuestButton(when { busy -> "Working…"; q.state == QuestState.PICKED -> "Print it"; else -> "Print again" }, true, !busy, Modifier.weight(1f)) {
                    if (SlipPrinter.allowed(ctx)) print() else ask.launch(SlipPrinter.permissions)
                }
                if (q.state == QuestState.PICKED) QuestButton("Swap", false, !busy, Modifier.weight(1f)) { change { ReceiptQuest.swap(it, today) } }
                if (q.state != QuestState.DONE) QuestButton("Done", false, !busy, Modifier.weight(1f)) { done(today) }
            }
            if (q.state == QuestState.DONE) Text("Done at ${q.doneAt!!.toLocalTime()}", color = Green, fontSize = TextLink, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = 12.dp))
        }
        status?.let { Text(it, color = Muted, fontSize = TextSmall, modifier = Modifier.padding(start = 4.dp, top = 10.dp)) }
        QuestButton("Scan a quest", false, !busy, Modifier.fillMaxWidth().padding(top = 8.dp)) {
            scope.launch {
                val raw = scanCode(ctx) ?: return@launch
                val d = ReceiptQuest.parseLink(raw)
                if (d == null) snack.showSnackbar("That isn't a Receipt Quest code") else done(d)
            }
        }

        SettingRow("Print with the Daily Slip", "Today's quest comes out under the slip") { AppSwitch(withSlip) { withSlip = it; prefs.questWithSlip = it } }

        GroupLabel("Add your own")
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(mine, { mine = it.take(120) }, Modifier.weight(1f), shape = RoundedCornerShape(14.dp), colors = fieldColors(),
                placeholder = { Text("Photograph a good door") })
            QuestButton("Add", false, !busy && mine.isNotBlank()) {
                val text = mine
                change { v ->
                    val added = ReceiptQuest.add(v, text)
                    scope.launch { if (added) mine = ""; snack.showSnackbar(if (added) "Added. It'll come up one day" else "That one's already in the list") }
                }
            }
        }
        Text("They live in ${ReceiptQuest.LIST}. Edit or delete any of them in Obsidian.", color = Muted, fontSize = TextCaption, modifier = Modifier.padding(start = 4.dp, top = 6.dp))

        val before = log.filter { it.date != today && it.state != QuestState.PICKED }.takeLast(7).reversed()
        if (before.isNotEmpty()) {
            Box(Modifier.padding(top = 20.dp)) { GroupLabel("Recent") }
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { before.forEach { RecentQuest(it) { done(it.date) } } }
        }
        Box(Modifier.padding(bottom = 32.dp))
    }
}

@Composable
private fun QuestButton(label: String, main: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val ink = if (main) PaperInk else Paper
    Text(label, color = if (enabled) ink else ink.copy(alpha = 0.5f), fontSize = TextBody, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1,
        modifier = modifier.clip(CircleShape).then(if (main) Modifier.background(Paper) else Modifier.border(1.dp, Paper.copy(alpha = 0.5f), CircleShape))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp))
}

@Composable
private fun RecentQuest(d: QuestDay, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFFBFAF6)).padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(d.text, color = PaperInk, fontSize = TextLink, fontWeight = FontWeight.SemiBold)
            Text(Slip.shortDate(d.date), color = Color(0xFF4A5368), fontSize = TextCaption, fontFamily = FontFamily.Monospace)
        }
        if (d.state == QuestState.DONE) Text("★", color = PaperInk, fontSize = TextTitle, modifier = Modifier.padding(horizontal = 10.dp))
        else Text("Done", color = PaperInk, fontSize = TextSmall, fontWeight = FontWeight.Bold, modifier = Modifier.clip(CircleShape).clickable(onClick = onDone).padding(horizontal = 12.dp, vertical = 12.dp))
    }
}
