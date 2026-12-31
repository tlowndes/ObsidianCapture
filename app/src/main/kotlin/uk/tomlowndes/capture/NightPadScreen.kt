package uk.tomlowndes.capture

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val HM = DateTimeFormatter.ofPattern("HH:mm")
private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)

/** Tomorrow's trip: its first event, the drive from here, and the forecast. Call off the main thread. */
object NightLoader {
    /** Tomorrow's first event from the calendar alone: no travel or weather lookup, so it is instant. */
    fun quick(ctx: Context, v: Vault, now: LocalDateTime = LocalDateTime.now()): Trip {
        val e = NightPad.firstTomorrow(TripLoader.events(ctx, v), now)
        return Trip(e?.title, e?.start, e?.end, null, null, 0, null, now.toLocalDate().plusDays(1))
    }

    fun load(ctx: Context, v: Vault, now: LocalDateTime = LocalDateTime.now()): Trip {
        val events = TripLoader.events(ctx, v)
        val e = NightPad.firstTomorrow(events, now)
        // The travel line looks at one day from a start time, so ask it about tomorrow from midnight.
        val travel = e?.let { runCatching { TravelFetch.line(ctx, events, it.start.toLocalDate().atStartOfDay()) }.getOrNull() }?.takeIf { it.event == e }
        val w = runCatching { WeatherFetch.forDay(ctx, now.toLocalDate().plusDays(1)) }.getOrNull()
        return Trip(e?.title, e?.start, e?.end, travel?.leaveBy, travel?.minutes, w?.parts?.maxOfOrNull { it.rain } ?: 0, w?.low, now.toLocalDate().plusDays(1))
    }
}

/**
 * Night Pad (hangar-phase2): the evening version of Launch Pad. Charge, Bag and Wear for tomorrow's first event,
 * one at a time. Bag ticks carry over to the morning's Launch Pad, and the ready pass offers one alarm.
 */
@Composable
fun NightPadScreen(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var trip by remember { mutableStateOf<Trip?>(null) }
    var kit by remember { mutableStateOf<List<Kit>?>(null) }
    var kitsOn by remember { mutableStateOf(prefs.launchKitsOn) }
    var kitsOff by remember { mutableStateOf(prefs.launchKitsOff) }
    var ticked by remember { mutableStateOf(prefs.nightTicks) }
    var ready by remember { mutableIntStateOf(prefs.nightReady) }
    var printing by remember { mutableStateOf<ListDoc?>(null) }
    /** Opened from the Print section: the printout shows once tomorrow is loaded (print-tile-v1). */
    var toPrint by remember { mutableStateOf(PrintOpen.took("NIGHT")) }
    var checked by remember { mutableStateOf(false) }

    var reload by remember { mutableIntStateOf(0) }
    var packedOpen by remember { mutableStateOf(false) }
    LaunchedEffect(vault, reload) {
        val uri = vault ?: return@LaunchedEffect
        runCatching { VaultMirror.load<List<Kit>>(ctx, uri, { kit = it; if (trip == null) trip = NightLoader.quick(ctx, appVault(ctx, uri)) }) { v -> Kits.loadAll(v) } }
            .onSuccess { kit = it }
        if (trip == null) withContext(Dispatchers.IO) { runCatching { NightLoader.quick(ctx, appVault(ctx, uri)) } }.onSuccess { trip = it }
        withContext(Dispatchers.IO) { runCatching { val v = appVault(ctx, uri); Kits.loadAll(v) to NightLoader.load(ctx, v) } }
            .onSuccess { kit = it.first; trip = it.second; checked = true }.onFailure { snack.showSnackbar("Couldn't load Night Pad: ${it.message}") }
    }
    BackHandler { onBack() }

    val t = trip
    val k = kit
    val active = if (t != null && k != null) Kits.active(k, t, kitsOn, kitsOff) else emptyList()
    val items = if (t != null) NightPad.items(active, t) else emptyList()
    fun toggleKit(kit: Kit, on: Boolean) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        if (on) { kitsOn = kitsOn - kit.name; kitsOff = kitsOff + kit.name } else { kitsOff = kitsOff - kit.name; kitsOn = kitsOn + kit.name }
        prefs.launchKitsOn = kitsOn; prefs.launchKitsOff = kitsOff
    }
    fun tick(i: NightItem) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        ticked = ticked + i.item.name; prefs.nightTicks = ticked
        if (i.group == KitGroup.BAG) prefs.nightBag = prefs.nightBag + i.item.name
    }
    val next = items.firstOrNull { it.item.name !in ticked }
    LaunchedEffect(checked, k) {
        if (toPrint && checked && t != null && k != null) { toPrint = false; printing = NightPad.printDoc(items, ticked, t, LocalDate.now().plusDays(1)) }
    }

    fun put(i: NightItem) {
        ticked = ticked - i.item.name; prefs.nightTicks = ticked
        if (i.group == KitGroup.BAG) prefs.nightBag = prefs.nightBag - i.item.name
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        if (vault == null) { PadHeader("Night Pad", onBack); NoVault(); return@Column }
        val ready4 = t != null && k != null
        // The kits sit behind the page's name; Night Pad is the first of them.
        KitsView(
            vault, snack, pad = "Night Pad", homeTitle = "Night Pad", homeIcon = "",
            homeState = if (ready4) "${items.count { it.item.name in ticked }} of ${items.size}" else "",
            homeMenu = if (t == null || !ready4) emptyList() else buildList {
                add(PadAction("🖨 Print") { printing = NightPad.printDoc(items, ticked, t, LocalDate.now().plusDays(1)) })
                if (ticked.isNotEmpty()) add(PadAction("Start again") { ticked = emptySet(); prefs.nightTicks = ticked; prefs.nightBag = emptySet() })
            },
            homeSub = t?.let { tomorrowLine(it) }, onBack = onBack, onChanged = { reload++ },
        ) {
            if (t == null || k == null) LoadingLine("Loading tomorrow…")
            else Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    if (next == null && items.isNotEmpty()) {
                        ReadyPass(t, items)
                        Spacer(Modifier.height(12.dp))
                        NightPad.wakeAt(t, ready)?.let { wake ->
                            WakeCard(wake, ready, onChange = {
                                ready = listOf(30, 45, 60, 90).let { o -> o[(o.indexOf(ready) + 1).mod(o.size)] }; prefs.nightReady = ready
                            }) { setAlarm(ctx, wake, t) { scope.launch { snack.showSnackbar("No clock app found to set the alarm") } } }
                        }
                        val bag = items.count { it.group == KitGroup.BAG }
                        if (bag > 0) Text("Launch Pad will start with ${if (bag == 1) "this 1" else "these $bag"} already packed.", color = Muted, fontSize = TextSmall,
                            modifier = Modifier.padding(top = 12.dp))
                    } else listOf(KitGroup.CHARGE, KitGroup.BAG, KitGroup.WEAR).forEach { g ->
                        val rows = items.filter { it.group == g && it.item.name !in ticked }
                        if (rows.isNotEmpty()) {
                            Box(Modifier.padding(top = 8.dp)) { GroupLabel(groupName(g), color = Violet) }
                            rows.forEach { i -> NightRow(i, false) { tick(i) } }
                        }
                    }
                    PackedFold(items.filter { it.item.name in ticked }, packedOpen, { packedOpen = !packedOpen }, ::put)
                    KitLines(k, active) { kit, on -> toggleKit(kit, on) }
                    PageNote("Tip: Heads Up can buzz you at 21:00 to open this. Switch it on in Heads Up's settings.")
                }
                if (next != null) WideButton("Next: ${verb(next)}", Modifier.padding(top = 4.dp, bottom = 14.dp), colour = Violet) { tick(next) }
            }
        }
    }
    printing?.let { d -> PrintListSheet(d, snack) { printing = null } }
}

/** "Fri 1 Jan · Lunch with Mum 12:00 · leave 11:40 · 4° · 60% ☂": tomorrow, under the page's name. */
private fun tomorrowLine(t: Trip): String = listOfNotNull(
    LocalDate.now().plusDays(1).format(DAY),
    if (t.title == null) "nothing planned, just charge up" else "${t.title} ${t.start?.format(HM).orEmpty()}".trim(),
    LaunchPad.leaveBy(t)?.takeIf { t.title != null }?.let { "leave ${it.format(HM)}" },
    t.low?.let { "$it°" }, t.rainChance.takeIf { it > 0 }?.let { "$it% ☂" },
).joinToString(" · ")

private fun groupName(g: KitGroup) = when (g) { KitGroup.CHARGE -> "Charge"; KitGroup.BAG -> "Bag"; KitGroup.WEAR -> "Wear" }

private fun verb(i: NightItem): String {
    val n = i.item.name.lowercase(Locale.UK)
    return when (i.group) { KitGroup.CHARGE -> "$n on charge"; KitGroup.BAG -> "pack $n"; KitGroup.WEAR -> "lay out $n" }
}

/** Opens the clock app with the alarm filled in. Flight Deck doesn't set alarms itself. */
private fun setAlarm(ctx: Context, at: LocalDateTime, t: Trip, onMissing: () -> Unit) {
    val by = LaunchPad.leaveBy(t)
    val intent = Intent(AlarmClock.ACTION_SET_ALARM)
        .putExtra(AlarmClock.EXTRA_HOUR, at.hour).putExtra(AlarmClock.EXTRA_MINUTES, at.minute)
        .putExtra(AlarmClock.EXTRA_MESSAGE, listOfNotNull(t.title, by?.let { "leave by ${it.format(HM)}" }).joinToString(" · ").ifEmpty { "Flight Deck" })
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(intent) }.onFailure { onMissing() }
}

@Composable
private fun NightRow(i: NightItem, done: Boolean, onTick: () -> Unit) =
    LineRow("${i.item.emoji.ifBlank { "•" }}  ${i.item.name}", sub = i.item.reason ?: i.kit, titleColour = if (done) Muted else TextMain,
        onClick = onTick, lead = { TickBox(done, onTick) })

/** Everything's ticked: what's charging, in the bag and laid out, and where you're off to. */
@Composable
private fun ReadyPass(t: Trip, items: List<NightItem>) {
    HeroCard("Ready for tomorrow", labelColour = Violet, tint = VioletTint, line = NightLine) {
        HeroTitle(t.title ?: "Nothing planned")
        LaunchPad.leaveBy(t)?.takeIf { t.title != null }?.let { Text("Leave by ${it.format(HM)}", color = Muted, fontSize = TextSmall) }
        Spacer(Modifier.height(8.dp))
        listOf(KitGroup.CHARGE to "Charging", KitGroup.BAG to "Bag", KitGroup.WEAR to "Wear").forEach { (g, label) ->
            val names = items.filter { it.group == g }.map { it.item.name }
            if (names.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(label, color = Muted, fontSize = TextSmall, modifier = Modifier.weight(0.35f))
                Text("${names.joinToString(", ")} ✓", fontSize = TextSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun WakeCard(wake: LocalDateTime, ready: Int, onChange: () -> Unit, onSet: () -> Unit) {
    SurfaceCard {
        GroupLabel("Wake up")
        Text("Alarm ${wake.format(HM)} gives you ${if (ready % 60 == 0) "${ready / 60} hour${if (ready > 60) "s" else ""}" else "$ready min"}",
            fontSize = TextBody, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WideButton("Change", Modifier.weight(1f), primary = false, colour = Violet, onClick = onChange)
            WideButton("Set alarm", Modifier.weight(1f), colour = Violet, onClick = onSet)
        }
    }
}

@Composable
private fun PackedFold(done: List<NightItem>, open: Boolean, onFold: () -> Unit, onUndo: (NightItem) -> Unit) {
    if (done.isEmpty()) return
    PadCard(Modifier.padding(top = 10.dp)) {
        FoldRow("${done.size} packed", open, onFold)
        if (open) done.forEach { i -> NightRow(i, true) { onUndo(i) } }
    }
}
