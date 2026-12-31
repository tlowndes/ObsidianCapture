package uk.tomlowndes.capture

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ReceiptSheet = Color(0xFFF7F4EC)
private val ReceiptInk = Color(0xFF161410)

/** Gathering today's receipt from the vault and saving it. */
internal object DayReceipts {
    fun make(ctx: Context, uri: Uri, day: LocalDate, o: ReceiptOptions): SavedReceipt {
        val v = appVault(ctx, uri)
        val lists = VaultWriter(ctx, uri).listTaskLists().also { TaskSnapshot.save(ctx, it) }
        val (moved, allTomorrow) = MovedLog.on(ctx, day, lists.open)
        val data = DayReceipt.gather(
            day, WeeklyReview.doneFrom(lists.done, day), ReceiptQuest.loadLog(v),
            FlightNotes.loadSince(v, day), Habits.load(v), moved, allTomorrow,
        )
        return ReceiptBook.make(v, data, o)
    }

    /** The week so far, Monday to [day]. */
    fun makeWeek(ctx: Context, uri: Uri, day: LocalDate, o: ReceiptOptions): SavedReceipt {
        val v = appVault(ctx, uri)
        val lists = VaultWriter(ctx, uri).listTaskLists()
        val from = day.minusDays(6)
        val totals = Recaps.week(
            WeeklyReview.doneFrom(lists.done, day), FlightNotes.loadSince(v, from), ReceiptQuest.loadLog(v), Habits.load(v), day,
        )
        return ReceiptBook.makeWeek(v, totals, o)
    }
}

/**
 * Day Receipt (day-receipt-v1): today as a till receipt, saved to the month's note as it's shown, with switches for
 * each part and the earlier ones underneath.
 */
@Composable
fun DayReceiptScreen(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, inStep: Boolean = false, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val day = remember { DayReceipt.dayOf(LocalDateTime.now()) }
    var options by remember { mutableStateOf(prefs.receiptOptions) }
    var receipt by remember { mutableStateOf<SavedReceipt?>(null) }
    var past by remember { mutableStateOf<List<SavedReceipt>>(emptyList()) }
    /** An earlier receipt being looked at; today's when null. */
    var looking by remember { mutableStateOf<SavedReceipt?>(null) }
    var weekly by remember { mutableStateOf(PrintOpen.took("RECEIPT_WEEK")) }
    var failed by remember { mutableStateOf<String?>(null) }
    var switches by remember { mutableStateOf(false) }
    var offered by remember { mutableStateOf(prefs.receiptInShutDown) }

    LaunchedEffect(vault, options, weekly) {
        val uri = vault ?: return@LaunchedEffect
        receipt = null
        runCatching {
            withContext(Dispatchers.IO) {
                val r = if (weekly) DayReceipts.makeWeek(ctx, uri, day, options) else DayReceipts.make(ctx, uri, day, options)
                r to ReceiptBook.all(appVault(ctx, uri)).filterNot { it.date == r.date && it.week == r.week }
            }
        }.onSuccess { receipt = it.first; past = it.second; failed = null }
            .onFailure { failed = it.message ?: "Couldn't make your receipt" }
    }

    // As a step in Shut down it sits under that screen's header and side padding.
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = if (inStep) 0.dp else 18.dp)) {
        if (!inStep) Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (looking != null) looking = null else onBack() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Muted) }
            Text(if (looking?.week ?: weekly) "Weekly Receipt" else "Day Receipt", fontSize = TextTitle, fontWeight = FontWeight.Bold, color = Paper, modifier = Modifier.weight(1f))
        }
        if (vault == null) { Text("Pick your vault in Settings first.", color = Muted); return@Column }
        if (looking == null) {
            if (day.dayOfWeek == java.time.DayOfWeek.SUNDAY) Text("It's Sunday, so your weekly receipt is ready too.", color = Muted, fontSize = TextSmall,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false to "Today", true to "This week").forEach { (week, label) ->
                    val on = weekly == week
                    Text(label, color = if (on) Primary else Muted, fontSize = TextSmall, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(CircleShape).background(if (on) PrimaryTint else Surface1)
                            .clickable { weekly = week }.padding(horizontal = 16.dp, vertical = 8.dp))
                }
            }
        }
        failed?.let { Text(it, color = Muted, modifier = Modifier.padding(4.dp)) }
        val shown = looking ?: receipt
        if (shown == null) { if (failed == null) Text("Ringing it up…", color = Muted, modifier = Modifier.padding(4.dp)); return@Column }
        ReceiptPaper(shown.lines)
        ReceiptButtons(shown.lines, snack) { if (looking != null) looking = null else onBack() }
        if (looking != null) return@Column

        Text(if (switches) "Hide the switches" else "What's on it", color = Primary, fontSize = TextLink,
            modifier = Modifier.padding(top = 14.dp).clickable { switches = !switches }.padding(4.dp))
        if (switches) {
            fun set(o: ReceiptOptions) { options = o; prefs.receiptOptions = o }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1).padding(horizontal = 14.dp, vertical = 4.dp)) {
                ReceiptSwitch("Tasks done", options.tasks) { set(options.copy(tasks = it)) }
                ReceiptSwitch("Task names", options.names) { set(options.copy(names = it)) }
                ReceiptSwitch("Side quest", options.quests) { set(options.copy(quests = it)) }
                ReceiptSwitch("Focus time", options.focus) { set(options.copy(focus = it)) }
                ReceiptSwitch("Drinks", options.drinks) { set(options.copy(drinks = it)) }
                ReceiptSwitch("Moved tasks", options.moved) { set(options.copy(moved = it)) }
                ReceiptSwitch("Mood", options.mood) { set(options.copy(mood = it)) }
                ReceiptSwitch("Total word", options.total) { set(options.copy(total = it)) }
                ReceiptSwitch("Offer at the end of Shut down", offered) { offered = it; prefs.receiptInShutDown = it }
            }
        }

        if (!inStep && past.isNotEmpty()) {
            Text("EARLIER", color = Muted, fontSize = TextCaption, letterSpacing = 1.2.sp, modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 6.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1)) {
                past.take(60).forEach { r ->
                    Row(Modifier.fillMaxWidth().clickable { looking = r }.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Text((if (r.week) "Week of " else "") + r.date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)),
                            modifier = Modifier.weight(1f))
                        Text(r.total.orEmpty(), color = Muted, fontSize = TextSmall)
                    }
                }
            }
        }
        Text(" ", modifier = Modifier.padding(bottom = 60.dp))
    }
}

/** The receipt on screen, its text sized so a full line just fits. */
@Composable
internal fun ReceiptPaper(lines: List<String>) {
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(ReceiptSheet).padding(horizontal = 14.dp, vertical = 16.dp)) {
        // A monospace character is about 0.6 of its text size wide.
        val size = with(LocalDensity.current) { (maxWidth / (DayReceipt.WIDTH * 0.62f)).toSp() }
        Column(Modifier.fillMaxWidth()) {
            lines.forEach {
                Text(it.ifEmpty { " " }, color = ReceiptInk, fontFamily = FontFamily.Monospace, fontSize = size, lineHeight = size * 1.45f,
                    fontWeight = if (DayReceipt.bold(it)) FontWeight.Bold else FontWeight.Normal, softWrap = false)
            }
        }
    }
}

@Composable
private fun ReceiptSwitch(label: String, on: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), fontSize = TextLink)
        Switch(on, set)
    }
}

/** Print, Share and Done. Printing only happens when asked. */
@Composable
internal fun ReceiptButtons(lines: List<String>, snack: SnackbarHostState, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember(lines) { mutableStateOf<String?>(null) }

    fun print() {
        if (busy) return
        busy = true
        scope.launch {
            val r = runCatching { DayReceiptRender.print(ctx, lines) { status = it } }
            busy = false
            status = r.fold({ "Printed" }, { it.message ?: "Printing failed" })
            if (r.isFailure) snack.showSnackbar(status!!)
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got ->
        if (got.values.all { it }) print() else status = "Flight Deck needs Nearby devices to reach the printer."
    }

    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ReceiptButton(if (busy) "Working…" else "🖨 Print", true, Modifier.weight(1f)) {
            if (SlipPrinter.allowed(ctx)) print() else ask.launch(SlipPrinter.permissions)
        }
        ReceiptButton("Share", false, Modifier.weight(1f)) {
            scope.launch { runCatching { DayReceiptRender.share(ctx, lines) }.onFailure { snack.showSnackbar("Couldn't share it: ${it.message}") } }
        }
        ReceiptButton("Done", false, Modifier.weight(1f), onDone)
    }
    status?.let { Text(it, color = Muted, fontSize = TextSmall, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) }
}

@Composable
private fun ReceiptButton(text: String, filled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Text(text, color = if (filled) OnPrimary else TextMain, fontWeight = if (filled) FontWeight.Bold else FontWeight.Medium, fontSize = TextLink,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = modifier.clip(CircleShape).background(if (filled) Primary else Color.Transparent)
            .border(1.dp, if (filled) Primary else Outline, CircleShape).clickable(onClick = onClick).padding(vertical = 13.dp))
}
