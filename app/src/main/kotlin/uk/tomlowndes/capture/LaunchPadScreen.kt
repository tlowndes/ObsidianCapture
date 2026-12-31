package uk.tomlowndes.capture

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val PassViolet = Color(0xFF5B45C9)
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
    var editingKits by remember { mutableStateOf(startKit != null) }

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

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        when {
            vault == null -> { PadHeader("Launch Pad", onBack); Text("Pick your vault in Settings first.", color = Muted, modifier = Modifier.padding(top = 12.dp)) }
            t == null || k == null || timing == null -> { PadHeader("Launch Pad", onBack); Text("Loading today's trip…", color = Muted, modifier = Modifier.padding(top = 12.dp)) }
            editingKits || startKit != null -> KitsView(vault, snack, start = startKit?.takeIf { it != NEW_KIT } ?: k?.firstOrNull()?.name, startNew = startKit == NEW_KIT,
                pad = "Launch Pad", homeTitle = "Edit kits", homeIcon = "", homeState = "",
                homeMenu = emptyList(), onBack = { if (startKit != null) onBack() else editingKits = false }, onChanged = { reload++ }) {
                Text("Pick a kit to edit.", color = Muted, modifier = Modifier.padding(top = 12.dp))
            }
            else -> {
                PadHeader("Launch Pad", onBack, menu = menu)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text("Edit kits", color = Amber, fontSize = TextBody, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(CircleShape).clickable { editingKits = true }.padding(horizontal = 8.dp, vertical = 6.dp))
                }
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        DestinationCard(t, timing, items.count { it.name !in ticked && it.name !in skipped })
                        KitChips(k, active) { kit, on -> toggleKit(kit, on) }
                        if (late) LateBanner(timing, all.size - items.size)
                        LeftCard(packs, ticked, skipped, night, did, folded, onFold = { folded = !folded }, onTick = ::tick, onSkip = ::skip, onUnskip = ::unskip, onStamp = ::stamp)
                        Spacer(Modifier.height(16.dp))
                    }
                    UndoLine(undo)
                    if (nextItem == null && nextDid == null) Box(Modifier.padding(bottom = 14.dp)) {
                        Big("All set, go", Amber) { scope.launch { snack.showSnackbar("Have a good one") }; onBack() }
                    } else Box(Modifier.height(14.dp))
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
private fun LeftCard(
    packs: List<KitPack>, ticked: Set<String>, skipped: Set<String>, night: Set<String>, did: List<DidStatus>, folded: Boolean,
    onFold: () -> Unit, onTick: (String) -> Unit, onSkip: (String) -> Unit, onUnskip: (String) -> Unit, onStamp: (DidCheck) -> Unit,
) {
    val items = packs.flatMap { it.items }
    val left = packs.map { p -> p.kit to p.items.filter { it.name !in ticked && it.name !in skipped } }.filter { it.second.isNotEmpty() }
    val gone = items.filter { it.name in ticked || it.name in skipped }
    val didDone = did.filter { it.at != null }
    val didLeft = did.filter { it.at == null }
    if (items.isEmpty() && did.isEmpty()) return
    PadCard {
        // One kit is just a list; two or more get a small heading each.
        left.forEachIndexed { g, (kit, rows) ->
            if (g > 0) HorizontalDivider(color = PadLine)
            if (packs.size > 1) PadHeading(kit.name)
            rows.forEachIndexed { n, i ->
                if (n > 0) HorizontalDivider(color = PadLine)
                GrabRow(i, done = false, skipped = false, night = false, onTap = { onTick(i.name) }, onSkip = { onSkip(i.name) })
            }
        }
        didLeft.forEachIndexed { n, s ->
            if (n > 0 || left.isNotEmpty()) HorizontalDivider(color = PadLine)
            Row(Modifier.fillMaxWidth().clickable { onStamp(s.check) }.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                EmojiCell(s.check.emoji, PadSoft)
                Text(s.check.question, color = PadInk, fontSize = TextBody, modifier = Modifier.weight(1f))
                SkipSlot(show = false, onSkip = null)
                PadTick(false)
            }
        }
        val skips = gone.count { it.name in skipped }
        val lastNight = gone.count { it.name in night && it.name !in skipped }
        val grabbed = gone.size - skips - lastNight
        val packed = grabbed + lastNight
        val words = listOfNotNull(
            "Packed · $packed".takeIf { packed > 0 }, "Tap to undo".takeIf { packed > 0 },
            "${didDone.size} checked".takeIf { didDone.isNotEmpty() }, "$skips skipped".takeIf { skips > 0 },
        ).joinToString(" · ")
        if (words.isNotEmpty()) {
            if (left.isNotEmpty() || didLeft.isNotEmpty()) HorizontalDivider(color = PadLine)
            FoldRow(words, !folded, onClick = onFold)
            if (!folded) {
                gone.forEach { i ->
                    val skip = i.name in skipped
                    HorizontalDivider(color = PadLine)
                    GrabRow(i, done = true, skipped = skip, night = i.name in night, onTap = { if (skip) onUnskip(i.name) else onTick(i.name) }, onSkip = null)
                }
                didDone.forEach { s ->
                    HorizontalDivider(color = PadLine)
                    Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        EmojiCell(s.check.emoji, PadSoft)
                        Text(s.check.name, color = PadSoft, fontSize = TextBody, modifier = Modifier.weight(1f))
                        Text(s.at?.format(HM).orEmpty(), color = PadSoft, fontSize = TextSmall)
                    }
                }
            }
        }
    }
}

/** One thing to take. Tap ticks it (or puts it back when it's done); hold to skip it for today. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GrabRow(i: KitItem, done: Boolean, skipped: Boolean, night: Boolean, onTap: () -> Unit, onSkip: (() -> Unit)?) {
    var menu by remember(i.name) { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().combinedClickable(onLongClick = { if (onSkip != null) menu = true }, onClick = onTap).padding(vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            EmojiCell(i.emoji, PadSoft)
            // The name and its reason share all the room up to the tick, which keeps the ticks in one column.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(i.name, color = if (done) PadSoft else PadInk, fontSize = TextBody,
                    textDecoration = if (skipped) TextDecoration.LineThrough else null, modifier = Modifier.weight(1f, fill = false))
                if (night) Text("  ☾ last night", color = PassViolet, fontSize = TextCaption)
                else if (!done && i.reason != null) Text("  ${i.reason}", color = PadAmber, fontSize = TextCaption, fontWeight = FontWeight.SemiBold)
            }
            SkipSlot(show = onSkip != null && !done && !skipped, onSkip = onSkip)
            if (skipped) Text("Put back", color = PadAmber, fontSize = TextSmall, fontWeight = FontWeight.SemiBold) else PadTick(done)
        }
        if (onSkip != null) DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text("Skip today") }, onClick = { menu = false; onSkip() })
        }
    }
}

/**
 * Which other kits come today: a line each, to bring it or leave it. A kit that comes every trip only shows here once
 * it has been left at home.
 */
@Composable
private fun DestinationCard(t: Trip, timing: Timing, left: Int) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(16.dp)).background(Surface1)
            .border(1.dp, Outline, RoundedCornerShape(16.dp)).padding(14.dp)
    ) {
        Text(t.title ?: "Everyday list", fontSize = TextTitle, fontWeight = FontWeight.SemiBold, color = TextMain)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(LaunchPad.leaveBy(t)?.let { "Leave by ${it.format(HM)}" } ?: "No leave-by yet", fontSize = TextSmall, color = Muted, modifier = Modifier.weight(1f), fontFamily = FontFamily.Monospace)
            Text("$left left", fontSize = TextSmall, color = Amber, fontWeight = FontWeight.SemiBold)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KitChips(kits: List<Kit>, active: List<Kit>, onToggle: (Kit, Boolean) -> Unit) {
    Column(Modifier.padding(bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("ACTIVE KITS", fontSize = TextCaption, letterSpacing = 1.1.sp, color = Faint, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("Tap to toggle · no swipe", fontSize = TextCaption, color = Faint)
        }
        FlowRow(
            Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            kits.forEach { kit ->
                val on = active.any { it.name == kit.name }
                Text(
                    kit.name, fontSize = TextSmall, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (on) Amber else Muted,
                    modifier = Modifier.clip(CircleShape).background(if (on) AmberTint else Surface1)
                        .border(1.dp, if (on) Amber else Outline, CircleShape)
                        .clickable { onToggle(kit, on) }.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
internal fun Big(label: String, bg: Color, onClick: () -> Unit) =
    Text(label, color = OnPrimary, fontSize = TextBody, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1,
        modifier = Modifier.fillMaxWidth().clip(CircleShape).background(bg).clickable(onClick = onClick).padding(vertical = 15.dp))
