package uk.tomlowndes.capture

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val HM = DateTimeFormatter.ofPattern("HH:mm")

/** Hangar's ＋ New kit tile: Launch Pad opens with the New kit sheet up. */
internal const val NEW_KIT = "＋new"

/** Today's trip, read from the cached calendars, the travel line and the weather. Call off the main thread. */
object TripLoader {
    fun events(ctx: Context, v: Vault): List<CalEvent> {
        val on = runCatching { CalendarConfig.load(v).filter { it.enabled }.map { it.id }.toSet() }.getOrDefault(emptySet())
        return CalendarSync.cached(ctx).filter { it.id in on || it.id == AppEvents.CAL_ID }.flatMap { it.events }
    }

    /** The trip from the calendar alone: no travel or weather lookup, so it is instant. */
    fun quick(ctx: Context, v: Vault, now: LocalDateTime = LocalDateTime.now()): Trip {
        val skip = AppPrefs(ctx).launchSkip
        val e = LaunchPad.nextEvent(events(ctx, v).filter { it.start.toString() != skip }, now)
        return Trip(e?.title, e?.start, e?.end, null, null, 0, null, now.toLocalDate())
    }

    fun load(ctx: Context, v: Vault, now: LocalDateTime = LocalDateTime.now()): Trip {
        val events = events(ctx, v)
        val skip = AppPrefs(ctx).launchSkip
        val travel = runCatching { TravelFetch.line(ctx, events, now) }.getOrNull()?.takeIf { it.event.start.toString() != skip }
        val e = travel?.event ?: LaunchPad.nextEvent(events.filter { it.start.toString() != skip }, now)
        val w = runCatching { WeatherFetch.today(ctx) }.getOrNull()
        return Trip(e?.title, e?.start, e?.end, travel?.leaveBy, travel?.minutes, w?.parts?.maxOfOrNull { it.rain } ?: 0, w?.low, now.toLocalDate())
    }
}

/**
 * Launch Pad (hangar-phase1): the leave-the-house pass, opened from Hangar or by tapping an NFC tag that holds
 * flightdeck://launch. Only what's left shows, with one big button to step through it (launch-pad-declutter-v1). Did I?
 * checks are the last lines; what's done folds away; the kits sit behind the page's name.
 */
@Composable
fun LaunchPadScreen(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, startKit: String? = null, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var trip by remember { mutableStateOf<Trip?>(null) }
    var kits by remember { mutableStateOf<List<Kit>?>(null) }
    // Kits tapped on or off for today (kits-backpack-v1).
    var kitsOn by remember { mutableStateOf(prefs.launchKitsOn) }
    var kitsOff by remember { mutableStateOf(prefs.launchKitsOff) }
    var did by remember { mutableStateOf<List<DidStatus>>(emptyList()) }
    // Bag items ticked in Night Pad last night start done, marked ☾.
    val night = remember { prefs.packedLastNight }
    var ticked by remember { mutableStateOf(prefs.launchTicks + night) }
    // Items skipped for today only (four-fixes-v1).
    var skipped by remember { mutableStateOf(prefs.launchSkips) }
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    var printing by remember { mutableStateOf<ListDoc?>(null) }
    /** Opened from the Print section: the printout shows once the trip and weather are in (print-tile-v1). */
    var toPrint by remember { mutableStateOf(PrintOpen.took("LAUNCH")) }
    var checked by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }

    val undo = remember { UndoSlot() }
    var folded by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) { while (true) { delay(20_000); now = LocalDateTime.now() } }
    LaunchedEffect(vault, reload) {
        val uri = vault ?: return@LaunchedEffect
        // Saved copy first, then the vault; the slow travel and weather lookups come last, so the list never waits on them.
        runCatching {
            VaultMirror.load<Pair<List<Kit>, List<DidStatus>>>(ctx, uri, { s -> kits = s.first; did = s.second; if (trip == null) trip = TripLoader.quick(ctx, appVault(ctx, uri)) }) { v ->
                Kits.loadAll(v) to DidI.today(v)
            }
        }.onSuccess { kits = it.first; did = it.second }.onFailure { snack.showSnackbar("Couldn't load Launch Pad: ${it.message}") }
        withContext(Dispatchers.IO) {
            runCatching { val v = appVault(ctx, uri); if (trip == null) trip = TripLoader.quick(ctx, v); TripLoader.load(ctx, v) }
        }.onSuccess { trip = it }
        checked = true
    }
    BackHandler { onBack() }

    // Tap a ticked row to clear it. Night's ticks stay as they are.
    fun tick(name: String) {
        if (name in night) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        if (name in ticked) { ticked = ticked - name; prefs.launchTicks = ticked; return }
        ticked = ticked + name; prefs.launchTicks = ticked
        undo.show("$name grabbed") { ticked = ticked - name; prefs.launchTicks = ticked }
    }
    fun skip(name: String) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        skipped = skipped + name; prefs.launchSkips = skipped
        undo.show("$name skipped") { skipped = skipped - name; prefs.launchSkips = skipped }
    }
    fun unskip(name: String) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); skipped = skipped - name; prefs.launchSkips = skipped }
    fun stamp(c: DidCheck) {
        val uri = vault ?: return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { DidI.stamp(appVault(ctx, uri), c.name) } }
                .onSuccess { s ->
                    did = did.map { if (it.check == c) it.copy(at = s.time) else it }; DidWidgets.changed(ctx)
                    undo.show("${c.name} logged") {
                        scope.launch {
                            withContext(Dispatchers.IO) { runCatching { val v = appVault(ctx, uri); DidI.undo(v, LocalDate.now(), s); DidI.today(v) } }
                                .onSuccess { did = it; DidWidgets.changed(ctx) }.onFailure { snack.showSnackbar("Couldn't undo: ${it.message}") }
                        }
                    }
                }
                .onFailure { snack.showSnackbar("Couldn't save: ${it.message}") }
        }
    }

    fun toggleKit(kit: Kit, active: Boolean) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        if (active) { kitsOn = kitsOn - kit.name; kitsOff = kitsOff + kit.name } else { kitsOff = kitsOff - kit.name; kitsOn = kitsOn + kit.name }
        prefs.launchKitsOn = kitsOn; prefs.launchKitsOff = kitsOff
    }

    val t = trip
    val k = kits
    val timing = t?.let { LaunchPad.timing(it, now) }
    val late = (timing?.lateBy ?: 0) > 0
    val active = if (t != null && k != null) Kits.active(k, t, kitsOn, kitsOff) else emptyList()
    val packs = if (t != null) Kits.packs(active, t, kitsOn).map { if (late) it.copy(items = LaunchPad.essentials(it.items)) else it } else emptyList()
    val all = if (t != null) Kits.packs(active, t, kitsOn).flatMap { it.items } else emptyList()
    val items = packs.flatMap { it.items }
    val nextItem = items.firstOrNull { it.name !in ticked && it.name !in skipped }
    val nextDid = did.firstOrNull { it.at == null }

    val done = items.filter { it.name in ticked && it.name !in skipped }
    val didDone = did.filter { it.at != null }

    fun startAgain() {
        ticked = night; prefs.launchTicks = ticked; skipped = emptySet(); prefs.launchSkips = skipped; undo.clear()
    }
    LaunchedEffect(checked, k) {
        if (toPrint && checked && t != null && k != null) { toPrint = false; printing = Kits.passDoc(packs, ticked + skipped, LocalDate.now()) }
    }
    val menu = buildList {
        add(PadAction("🧾 Print") { printing = Kits.passDoc(packs, ticked + skipped, LocalDate.now()) })
        if (t?.start != null) add(PadAction("Not going") { prefs.launchSkip = t.start.toString(); ticked = night; prefs.launchTicks = ticked; undo.clear(); reload++ })
        if ((ticked - night).isNotEmpty() || skipped.isNotEmpty()) add(PadAction("Start again") { startAgain() })
    }

    val toGo = items.count { it.name !in ticked && it.name !in skipped } + did.count { it.at == null }
    val by = t?.let { LaunchPad.leaveBy(it) }
    val headline = when {
        t?.title == null -> "Everyday list · $toGo left"
        by == null || timing == null -> "${t.title} · $toGo left"
        late -> "${t.title} · leave by ${by.format(HM)}"
        (timing.minutesLeft ?: 99) < 60 -> "${t.title}. Leave in ${timing.minutesLeft} min, by ${by.format(HM)}"
        else -> "${t.title}. Leave by ${by.format(HM)} · $toGo left"
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        if (vault == null) { PadHeader("Launch Pad", onBack); NoVault(); return@Column }
        // The kits sit behind the page's name; Today is the first of them.
        KitsView(
            vault, snack, start = startKit?.takeIf { it != NEW_KIT }, startNew = startKit == NEW_KIT,
            pad = "Launch Pad", homeTitle = "Today", homeIcon = "", homeState = if (t == null || k == null) "" else "${items.size - items.count { it.name !in ticked && it.name !in skipped }} of ${items.size}",
            homeMenu = if (t == null || k == null) emptyList() else menu, homeSub = headline.takeIf { t != null && k != null }, homeSubColour = if (t?.title != null) Amber else Muted,
            onBack = onBack, onChanged = { reload++ },
        ) {
            if (t == null || k == null || timing == null) LoadingLine("Loading today's trip…")
            else Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    if (late) LateBanner(timing, all.size - items.size)
                    LeftList(packs, ticked, skipped, night, did, folded, onFold = { folded = !folded }, onTick = ::tick, onSkip = ::skip, onUnskip = ::unskip, onStamp = ::stamp)
                    KitLines(k, active) { kit, on -> toggleKit(kit, on) }
                    Spacer(Modifier.height(16.dp))
                }
                UndoLine(undo)
                Row(Modifier.padding(top = 4.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    when {
                        nextItem != null -> {
                            WideButton("Got ${nextItem.name.lowercase(Locale.UK)}", Modifier.weight(1f)) { tick(nextItem.name) }
                            WideButton("Skip", Modifier.width(96.dp), primary = false) { skip(nextItem.name) }
                        }
                        nextDid != null -> WideButton("${nextDid.check.name}: yes, done") { stamp(nextDid.check) }
                        else -> WideButton("All set, go") { scope.launch { snack.showSnackbar("Have a good one") }; onBack() }
                    }
                }
            }
        }
    }
    printing?.let { d -> PrintListSheet(d, snack) { printing = null } }
}

@Composable
private fun LateBanner(timing: Timing, trimmed: Int) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(16.dp)).background(AmberTint).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text("Running ${timing.lateBy} min late", fontSize = TextTitle, fontWeight = FontWeight.Bold, color = Amber)
        Text(
            (timing.arriveAt?.let { "That's fine. Leave now and you'll get there about ${it.format(HM)}." } ?: "That's fine. Leave when you can.") +
                if (trimmed > 0) " Only the essentials are left on the list." else "",
            color = TextMain, fontSize = TextSmall
        )
    }
}

/** What's left to grab, then the Did I? checks. What's done or skipped folds into the last line. */
@Composable
private fun LeftList(
    packs: List<KitPack>, ticked: Set<String>, skipped: Set<String>, night: Set<String>, did: List<DidStatus>, folded: Boolean,
    onFold: () -> Unit, onTick: (String) -> Unit, onSkip: (String) -> Unit, onUnskip: (String) -> Unit, onStamp: (DidCheck) -> Unit,
) {
    val items = packs.flatMap { it.items }
    val left = packs.map { p -> p.kit to p.items.filter { it.name !in ticked && it.name !in skipped } }.filter { it.second.isNotEmpty() }
    val gone = items.filter { it.name in ticked || it.name in skipped }
    val didDone = did.filter { it.at != null }
    // One kit is just a list; two or more get a small heading each.
    left.forEach { (kit, rows) ->
        if (packs.size > 1) PadHeading(kit.name)
        rows.forEach { i -> GrabRow(i, done = false, skipped = false, night = false, onTap = { onTick(i.name) }, onSkip = { onSkip(i.name) }) }
    }
    did.filter { it.at == null }.forEach { s ->
        LineRow("${s.check.emoji}  ${s.check.question}", onClick = { onStamp(s.check) }, lead = { TickBox(false, { onStamp(s.check) }) })
    }
    val skips = gone.count { it.name in skipped }
    val lastNight = gone.count { it.name in night && it.name !in skipped }
    val grabbed = gone.size - skips - lastNight
    val words = listOfNotNull(
        "$grabbed grabbed".takeIf { grabbed > 0 }, "$lastNight packed last night".takeIf { lastNight > 0 },
        "${didDone.size} checked".takeIf { didDone.isNotEmpty() }, "$skips skipped".takeIf { skips > 0 },
    ).joinToString(" · ")
    if (words.isNotEmpty()) PadCard(Modifier.padding(top = 10.dp)) {
        FoldRow(words, !folded, onClick = onFold)
        if (!folded) {
            gone.forEach { i ->
                val skip = i.name in skipped
                GrabRow(i, done = true, skipped = skip, night = i.name in night, onTap = { if (skip) onUnskip(i.name) else onTick(i.name) }, onSkip = null)
            }
            didDone.forEach { s ->
                LineRow("${s.check.emoji}  ${s.check.name}", titleColour = Muted, trailing = { Text(s.at?.format(HM).orEmpty(), color = Muted, fontSize = TextSmall) })
            }
        }
    }
}

/** One thing to take. Tap ticks it (or puts it back when it's done); hold to skip it for today. */
@Composable
private fun GrabRow(i: KitItem, done: Boolean, skipped: Boolean, night: Boolean, onTap: () -> Unit, onSkip: (() -> Unit)?) {
    var menu by remember(i.name) { mutableStateOf(false) }
    Box {
        LineRow("${i.emoji.ifBlank { "•" }}  ${i.name}", sub = if (night) "☾ last night" else if (!done) i.reason else null, subColour = if (night) Violet else Muted,
            titleColour = if (done) Muted else TextMain, strike = skipped, onClick = onTap, onHold = { if (onSkip != null) menu = true },
            lead = { TickBox(done && !skipped, onTap) },
            trailing = { if (onSkip != null) SkipLink(onSkip) else if (skipped) Text("Put back", color = Primary, fontSize = TextSmall, fontWeight = FontWeight.SemiBold) })
        if (onSkip != null) DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text("Skip today") }, onClick = { menu = false; onSkip() })
        }
    }
}

/** Which kits come today: a line each, to bring it or leave it at home. */
@Composable
internal fun KitLines(kits: List<Kit>, active: List<Kit>, onToggle: (Kit, Boolean) -> Unit) {
    SectionLabel("Kits today")
    kits.forEach { kit ->
        val on = active.any { it.name == kit.name }
        Row(Modifier.fillMaxWidth().clickable { onToggle(kit, on) }.padding(horizontal = 2.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${kit.emoji}  ${kit.name} ${if (on) "comes" else "stays home"}", fontSize = TextBody, color = if (on) TextMain else Muted, modifier = Modifier.weight(1f))
            Text(if (on) "Leave it" else "Bring it", fontSize = TextLink, color = Primary, fontWeight = FontWeight.SemiBold)
        }
    }
}
