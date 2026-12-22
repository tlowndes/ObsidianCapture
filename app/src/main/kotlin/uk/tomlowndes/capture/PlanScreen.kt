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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Plan today and Shut down (build-queue T1). Morning: pick up to 3, with planned minutes against free time from the
 * calendar; Start the day dates them today. Evening (evening-week-v1): each task still open today, and anything that
 * slipped before, goes to Tomorrow, gets a date, or is dropped; then the check-in, then Night Pad if it's in Hangar.
 */
@Composable
fun PlanScreen(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, onOpenBrief: () -> Unit = {}, onOpenWeekly: () -> Unit = {}, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val now = remember { LocalDateTime.now() }
    val today = now.toLocalDate()
    var evening by remember { mutableStateOf(DayPlan.isEvening(now)) }
    var tasks by remember { mutableStateOf<List<TaskItem>?>(null) }
    val picked = remember { mutableStateListOf<String>() }
    val sorted = remember { mutableStateListOf<String>() }
    var dating by remember { mutableStateOf<TaskItem?>(null) }
    val events = remember { CalendarSync.cached(ctx).flatMap { it.events } }
    // Shut down in steps (evening-week-v1): 1 what's left, 2 check in, 3 tomorrow (only with Night Pad in Hangar).
    var step by remember { mutableIntStateOf(1) }
    var journalDone by remember { mutableStateOf(false) }
    var slippedOpen by remember { mutableStateOf(false) }
    val nightPad = remember { Hangar.parse(prefs.hangarTools)?.contains(HangarTool.NIGHT_PAD) == true }
    LaunchedEffect(vault) {
        val uri = vault ?: return@LaunchedEffect
        journalDone = runCatching { VaultMirror.load(ctx, uri, { journalDone = it }) { v -> Journal.written(v, today) } }.getOrDefault(false)
    }

    LaunchedEffect(vault) {
        val uri = vault ?: return@LaunchedEffect
        fun seed(all: List<TaskItem>) {
            tasks = all
            if (picked.isEmpty()) picked.addAll(all.filter { it.due == today && !Deck.isBill(it) }.take(DayPlan.PICK_MAX).map { it.raw })
        }
        // The last lists read show at once; the vault read below then refreshes them.
        withContext(Dispatchers.IO) { TaskSnapshot.load(ctx) }?.let { seed(it.open) }
        val lists = withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).listTaskLists() } }.getOrNull()
        if (lists != null) { TaskSnapshot.save(ctx, lists); if (tasks != lists.open) tasks = lists.open; if (picked.isEmpty()) seed(lists.open) }
        else if (tasks == null) tasks = emptyList()
    }

    fun write(f: VaultWriter.() -> Unit, after: () -> Unit = {}) {
        val uri = vault ?: return
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).f() } }
                .onSuccess { after() }.onFailure { snack.showSnackbar("Failed: ${it.message}") }
        }
    }

    /** Plan today / Shut down done: note it in the vault too (so Windows stops asking), then leave. */
    fun markDone(f: (Vault) -> Unit) {
        val uri = vault ?: return onBack()
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { f(appVault(ctx, uri)) } }
            onBack()
        }
    }

    @Composable
    fun LeftRow(t: TaskItem, late: String? = null) {
        val done = t.raw in sorted
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f)) {
                Text(TaskViews.plainText(t), fontSize = 13.5.sp, color = if (done) Muted else TextMain,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, textDecoration = if (done) TextDecoration.LineThrough else null)
                if (late != null && !done) Text(late, fontSize = 12.sp, color = Warn)
            }
            if (!done) {
                SmallPill("Tomorrow") { sorted.add(t.raw); write({ rescheduleTask(t, today.plusDays(1)) }) }
                SmallPill("Date") { dating = t }
                SmallPill("✕", Warn) { sorted.add(t.raw); write({ cancelTask(t, today) }) }
            }
        }
    }

    fun finish() { prefs.shutDownOn = today.toString(); markDone { DeckConfig.markShutDown(it, today) } }
    // Sunday adds a "This week" step (one-home-v1): the weekly review, between the check-in and Night Pad.
    val sunday = today.dayOfWeek == java.time.DayOfWeek.SUNDAY
    val steps = listOfNotNull(1, if (journalDone) null else 2, if (sunday) 3 else null, if (nightPad) 4 else null)
    fun next() { steps.firstOrNull { it > step }?.let { step = it } ?: finish() }
    fun nextLabel() = when (steps.firstOrNull { it > step }) { 2 -> "Next · check in"; 3 -> "Next · this week"; 4 -> "Next · tomorrow"; else -> "Done for today" }

    if (evening && step > 1) {
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
            StepHeader(steps, step, onBack = { step = steps.lastOrNull { it < step } ?: 1 })
            if (step == 2) {
                Box(Modifier.weight(1f, fill = false)) {
                    val on = events.count { !it.allDay && it.on(today) }
                    JournalSheet(vault, on, snack) { journalDone = true; next() }
                }
                Text("Skip check-in", fontSize = 13.sp, color = Muted, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().clickable { next() }.padding(vertical = 14.dp))
            } else if (step == 3) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Text("It's Sunday. A quick look back at the week: what got done, what slipped, and what to carry on.", fontSize = 14.sp, color = Muted,
                        modifier = Modifier.padding(top = 8.dp, bottom = 14.dp))
                    Text("🗓 Open the weekly review ›", color = OnPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().clip(CircleShape).background(Primary).clickable(onClick = onOpenWeekly).padding(vertical = 13.dp))
                }
                Text(nextLabel(), color = Primary, fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().clickable { next() }.padding(vertical = 14.dp))
            } else {
                Box(Modifier.weight(1f)) { NightPadScreen(vault, prefs, snack) { finish() } }
                Text("Done for today", color = OnPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 12.dp).fillMaxWidth().clip(CircleShape).background(Primary).clickable { finish() }.padding(vertical = 13.dp))
            }
        }
        return
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Muted) }
            Text(if (evening) "Shut down" else "Plan today", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (evening && steps.size > 1) Text("1 of ${steps.size}", fontSize = 13.sp, color = Muted, modifier = Modifier.padding(end = 6.dp))
            // The morning briefing is the Daily Brief now (daily-brief-v1): this opens its page.
            if (!evening) Text("☀️ Brief", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Primary,
                modifier = Modifier.clip(CircleShape).border(1.dp, Outline, CircleShape).clickable(onClick = onOpenBrief).padding(horizontal = 12.dp, vertical = 6.dp))
        }
        if (evening && steps.size > 1) StepBar(steps, step)
        Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppChip(!evening, { evening = false }, { Text("☀️ Plan") })
            AppChip(evening, { evening = true }, { Text("🌙 Shut down") })
        }
        val all = tasks ?: return@Column
        val todayEvents = events.filter { !it.allDay && it.on(today) }
        val busy = todayEvents.sumOf { java.time.Duration.between(it.start, it.end).toMinutes().toInt() }
        Text(
            today.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)) + " · ${todayEvents.size} events take ${TaskRules.minutesLabel(busy.coerceAtLeast(0))}",
            fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted, modifier = Modifier.padding(bottom = 10.dp)
        )

        if (!evening) {
            val list = DayPlan.candidates(all, today)
            val chosen = all.filter { it.raw in picked }
            val planned = DayPlan.planned(chosen)
            val free = DayPlan.freeMinutes(events, now)
            Row(Modifier.fillMaxWidth()) {
                Text("Planned ", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted)
                Text(TaskRules.minutesLabel(planned), fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = if (planned > free) Amber else Green, modifier = Modifier.weight(1f))
                Text("free ${TaskRules.minutesLabel(free)}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted)
            }
            Box(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp).height(8.dp).clip(CircleShape).background(Surface2)) {
                Box(Modifier.fillMaxWidth((planned.toFloat() / free.coerceAtLeast(1)).coerceIn(0f, 1f)).height(8.dp).background(if (planned > free) Amber else Purple))
            }
            GroupLabel("Pick up to ${DayPlan.PICK_MAX} · from Upcoming")
            ListCard(Modifier.padding(top = 6.dp)) {
                list.forEachIndexed { i, t ->
                    if (i > 0) HorizontalDivider(color = Outline)
                    val on = t.raw in picked
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            if (on) picked.remove(t.raw) else if (picked.size < DayPlan.PICK_MAX) picked.add(t.raw)
                        }.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TickBox(done = on, onClick = { if (on) picked.remove(t.raw) else if (picked.size < DayPlan.PICK_MAX) picked.add(t.raw) },
                            outline = if (TaskViews.isWork(t)) Amber else Primary, fill = if (TaskViews.isWork(t)) Amber else Primary)
                        Text(TaskViews.plainText(t), fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(TaskRules.minutesLabel(DayPlan.minutes(t)), fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Muted)
                    }
                }
            }
            Text(
                "Start the day", color = OnPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 14.dp).fillMaxWidth().clip(CircleShape).background(Primary).clickable {
                    val move = chosen.filter { it.due != today }
                    write({ move.forEach { rescheduleTask(it, today) } }) { prefs.plannedOn = today.toString(); markDone { DeckConfig.markPlanned(it, today, picked.mapNotNull { r -> all.firstOrNull { t -> t.raw == r } }.map { t -> DayQueue.key(t) }) } }
                }.padding(vertical = 13.dp)
            )
            Text("Evening: Shut down shows what's left. Each task goes to Tomorrow, gets a date, or is dropped.",
                fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 10.dp, bottom = 16.dp))
        } else {
            val left = DayPlan.leftToday(all, today)
            // What slipped before today: overdue tasks that aren't bills (Triage's job, folded in here).
            val slipped = Triage.candidates(all, today).filter { it.due != null && it.raw !in left.map { l -> l.raw } }
            GroupLabel("What's left today")
            if (left.isEmpty()) Text("Nothing left for today. Nice one.", fontSize = 14.sp, color = Muted, modifier = Modifier.padding(vertical = 12.dp))
            else ListCard(Modifier.padding(top = 6.dp)) { left.forEachIndexed { i, t -> if (i > 0) HorizontalDivider(color = Outline); LeftRow(t) } }
            if (slipped.isNotEmpty()) {
                Box(Modifier.padding(top = 14.dp)) { GroupLabel("Slipped earlier · ${slipped.size}") }
                ListCard(Modifier.padding(top = 6.dp)) {
                    val shown = if (slippedOpen) slipped else slipped.take(1)
                    shown.forEachIndexed { i, t -> if (i > 0) HorizontalDivider(color = Outline); LeftRow(t, Triage.label(t, today)) }
                    if (!slippedOpen && slipped.size > 1) {
                        HorizontalDivider(color = Outline)
                        Text("+ ${slipped.size - 1} more ›", fontSize = 13.sp, color = Muted,
                            modifier = Modifier.fillMaxWidth().clickable { slippedOpen = true }.padding(horizontal = 14.dp, vertical = 10.dp))
                    }
                }
            }
            Text(
                nextLabel(), color = OnPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 14.dp, bottom = 16.dp).fillMaxWidth().clip(CircleShape).background(Primary).clickable { next() }
                    .padding(vertical = 13.dp)
            )
        }
    }

    dating?.let { t ->
        PickDateDialog(today.plusDays(1), onPick = { d -> dating = null; sorted.add(t.raw); write({ rescheduleTask(t, d) }) }, onDismiss = { dating = null })
    }
}

@Composable
private fun StepBar(steps: List<Int>, step: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        steps.forEach { s ->
            Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(when { s < step -> Green; s == step -> Primary; else -> Outline }))
        }
    }
}

@Composable
private fun StepHeader(steps: List<Int>, step: Int, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Muted) }
        Text("Shut down", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text("${steps.indexOf(step) + 1} of ${steps.size}", fontSize = 13.sp, color = Muted, modifier = Modifier.padding(end = 6.dp))
    }
    StepBar(steps, step)
}

@Composable
private fun SmallPill(text: String, colour: androidx.compose.ui.graphics.Color = Primary, onClick: () -> Unit) {
    Text(text, fontSize = 12.sp, color = colour, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(CircleShape).border(1.dp, Outline, CircleShape).clickable(onClick = onClick).padding(horizontal = 9.dp, vertical = 4.dp))
}
