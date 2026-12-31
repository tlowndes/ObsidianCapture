package uk.tomlowndes.capture

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val HM = DateTimeFormatter.ofPattern("HH:mm")

/** Where you got to when Heads Up pulled you out of something, so it's easy to pick up. */
object WhereIWas {
    const val PATH = "${MetaPaths.HOME}/Where I was.md"
    fun save(v: Vault, task: String, note: String, at: LocalDateTime = LocalDateTime.now()) {
        if (v.entry(PATH) == null) { v.mkdirs(MetaPaths.HOME); VaultIo.write(v, v.create(MetaPaths.HOME, "Where I was", "md"), "# Where I was\n\n") }
        VaultIo.edit(v, PATH) { lines ->
            while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.lastIndex)
            lines.add("- ${at.format(STAMP)} · $task · ${note.replace("\n", " ").trim()}")
        }
    }
}

/**
 * Heads Up (hangar-phase1). Settings for what buzzes and when; with [switching] it opens on the Focus switch view:
 * the time left, what's next, a one-line "where I was" note and one "5 more min".
 */
@Composable
fun HeadsUpScreen(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, switching: Boolean, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var focus by remember { mutableStateOf(Focus.state(ctx)) }
    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1_000); clock = System.currentTimeMillis(); focus = Focus.state(ctx) } }
    val showSwitch = switching && focus != null

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        PageHead("Heads Up", onBack)
        if (showSwitch) SwitchView(vault, prefs, snack, focus!!, clock, onDone = onBack)
        else Settings(prefs) { scope.launch { withContext(Dispatchers.IO) { runCatching { HeadsAlarms.reschedule(ctx) } } } }
    }
}

@Composable
private fun SwitchView(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, f: FocusState, clock: Long, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var next by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    LaunchedEffect(vault) {
        val uri = vault ?: return@LaunchedEffect
        next = withContext(Dispatchers.IO) {
            runCatching {
                val day = DaySnap.load(ctx, uri)
                DayQueue.next(day.tasks.filter { it.raw != f.raw }, day.picks, java.time.LocalDate.now(), prefs.laterToday)?.let { TaskViews.plainText(it) }
            }.getOrNull()
        }
    }
    val left = f.remaining(clock)
    val frac = if (f.totalMs > 0) (left.toFloat() / f.totalMs).coerceIn(0f, 1f) else 0f
    val canMore = prefs.headsExtendedFor != f.startedAt
    HeroCard("Wrapping up") {
        HeroTitle(f.task)
        Text("%d:%02d".format(left / 60_000, (left / 1000) % 60), fontSize = TextBig, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        Text("Time left on this one", color = Muted, fontSize = TextSmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp).height(4.dp).clip(PillShape).background(NextBorder)) {
            Box(Modifier.fillMaxWidth(frac).height(4.dp).background(Primary))
        }
        WideButton("Save note", enabled = note.isNotBlank()) {
            val uri = vault ?: return@WideButton
            scope.launch {
                withContext(Dispatchers.IO) { runCatching { WhereIWas.save(appVault(ctx, uri), f.task, note) } }
                    .onSuccess { snack.showSnackbar("Saved to Where I was"); onDone() }
                    .onFailure { snack.showSnackbar("Couldn't save: ${it.message}") }
            }
        }
    }
    OutlinedTextField(note, { note = it }, colors = fieldColors(), shape = CardShape, modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        placeholder = { Text("Where you got to, in one line") })
    WideButton(if (canMore) "5 more min" else "Extra time used", Modifier.padding(top = 10.dp), primary = false, enabled = canMore, colour = if (canMore) Primary else Muted) {
        if (HeadsAlarms.moreTime(ctx)) scope.launch { snack.showSnackbar("5 more minutes") }
    }
    SectionLabel("Next")
    RowSurface(next ?: "Take a breather")
    PageNote("Each warning buzzes differently: one tap at 10, two at 5, three long ones at 1.")
}

@Composable
private fun Settings(prefs: AppPrefs, onChanged: () -> Unit) {
    var leave by remember { mutableStateOf(prefs.headsLeave) }
    var events by remember { mutableStateOf(prefs.headsEvents) }
    var focus by remember { mutableStateOf(prefs.headsFocus) }
    var quiet by remember { mutableStateOf(prefs.headsQuiet) }
    var stages by remember { mutableStateOf(HeadsUp.parseStages(prefs.headsStages)) }
    val next = prefs.headsNext.takeIf { it > 0 }?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault()) }
    Text(if (!prefs.headsOn) "Off. Add Heads Up in Hangar to turn it on." else next?.let { "Next buzz ${it.format(HM)}" } ?: "On. Nothing to warn you about yet today.",
        color = Muted, fontSize = TextSmall, modifier = Modifier.padding(bottom = 6.dp))
    SectionLabel("Buzz me before…")
    ListCard {
        Toggle("Leave-by times", leave) { leave = it; prefs.headsLeave = it; onChanged() }
        HorizontalDivider(color = Outline)
        Toggle("Calendar events", events) { events = it; prefs.headsEvents = it; onChanged() }
        HorizontalDivider(color = Outline)
        Toggle("Focus ending", focus) { focus = it; prefs.headsFocus = it; onChanged() }
        // The 21:00 Night Pad buzz went in evening-week-v1: the evening nudge opens Shut down, which ends with Night Pad.
    }
    SectionLabel("Timing")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        HeadsUp.STAGES.forEach { m ->
            val on = m in stages
            AppChip(on, {
                val n = if (on) stages - m else stages + m
                if (n.isNotEmpty()) { stages = n.sortedDescending(); prefs.headsStages = HeadsUp.formatStages(n); onChanged() }
            }, { Text("$m min") })
        }
    }
    SectionLabel("Quiet")
    ListCard { Toggle("Not after 21:00 or before 07:00", quiet) { quiet = it; prefs.headsQuiet = it; onChanged() } }
    PageNote("Each warning buzzes differently: one tap at 10, two at 5, three long ones at 1.")
}

@Composable
private fun Toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().clickable { onChange(!on) }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = TextBody, modifier = Modifier.weight(1f))
        Switch(on, onChange, colors = SwitchDefaults.colors(checkedTrackColor = Primary, checkedThumbColor = OnPrimary))
    }
