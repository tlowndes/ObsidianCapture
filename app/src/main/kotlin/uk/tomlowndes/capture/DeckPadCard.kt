package uk.tomlowndes.capture

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

// deck-pads-calendar-v1: Launch Pad near leave-by, the calendar, and the kits. Getting tomorrow ready is in Shut down.

private val LaunchTop = Color(0xFF2C2414)
private val LaunchEdge = Color(0xFF5E4A26)

/** What the leaving card reads: today's trip and the kits. */
private data class PadData(val trip: Trip, val kits: List<Kit>)

/**
 * Leaving soon (daily-flow-v2): Launch Pad's next item with a button to tick it, only in the half hour before you
 * need to go and just after. Skip passes the item for today, and Open goes to the full page. Ticks are the same ones
 * the page uses. [onShowing] tells the Deck, which puts Now in the Then list while this is up.
 */
@Composable
internal fun LeavingCard(vault: Uri?, prefs: AppPrefs, refresh: Int, onShowing: (Boolean) -> Unit, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val launchOn = remember(refresh) { HangarTool.LAUNCH_PAD in Hangar.parse(prefs.hangarTools).orEmpty() }
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = LocalDateTime.now() } }
    var data by remember { mutableStateOf<PadData?>(null) }
    var tickRev by remember { mutableIntStateOf(0) }
    LaunchedEffect(vault, refresh) {
        val uri = vault ?: return@LaunchedEffect
        if (launchOn) data = withContext(Dispatchers.IO) {
            runCatching {
                val v = MirrorVault(appVault(ctx, uri), VaultMirror.dir(ctx)) // reads each kit note once
                PadData(TripLoader.load(ctx, v, LocalDateTime.now()), Kits.loadAll(v))
            }.getOrNull()
        }
    }
    val d = data?.takeIf { launchOn && DeckPad.which(now, LaunchPad.leaveBy(it.trip)) != null }
    LaunchedEffect(d != null) { onShowing(d != null) }
    if (d == null) return

    val t = d.trip
    val ticked = remember(tickRev, refresh) { prefs.launchTicks + prefs.packedLastNight }
    val skipped = remember(tickRev, refresh) { prefs.launchSkips }
    val timing = LaunchPad.timing(t, now)
    val late = timing.lateBy > 0
    val on = prefs.launchKitsOn
    val packs = Kits.packs(Kits.active(d.kits, t, on, prefs.launchKitsOff), t, on)
        .map { if (late) it.copy(items = LaunchPad.essentials(it.items)) else it }
    val live = packs.flatMap { it.items }.filter { it.name !in skipped }
    val got = live.count { it.name in ticked }
    val next = live.firstOrNull { it.name !in ticked }
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp).clip(shape).background(Brush.linearGradient(listOf(LaunchTop, Surface1)))
            .border(1.dp, LaunchEdge, shape).clickable(onClick = onOpen).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 14.dp)
    ) {
        Text("↗ LEAVING SOON", color = Amber, fontSize = TextCaption, fontFamily = FontFamily.Monospace, letterSpacing = 1.2.sp)
        HeroTitle(DeckPad.leavingHeadline(t.title, timing))
        Text(
            when {
                live.isEmpty() -> "Nothing to grab"
                next == null -> "All $got grabbed"
                else -> "$got of ${live.size} grabbed · next: ${next.name.lowercase(Locale.UK)}"
            }, color = Muted, fontSize = TextCaption, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis
        )
        Row(Modifier.fillMaxWidth().padding(top = 13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            if (next != null) {
                Text("✓ Got ${next.name.lowercase(Locale.UK)}", color = OnPrimary, fontSize = TextBody, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).clip(CircleShape).background(Amber).clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        prefs.launchTicks = prefs.launchTicks + next.name; tickRev++
                    }.padding(horizontal = 14.dp, vertical = 10.dp))
                HeroButton("Skip") { prefs.launchSkips = prefs.launchSkips + next.name; tickRev++ }
            }
            HeroButton("Open", onClick = onOpen)
        }
    }
}

/**
 * Calendar: the next three events across the coming week (Proton and the app's own), soonest first. Today's show
 * the time, later ones the day. The first gets "in 50m" when it's under two hours away. No events, no card.
 * Headed Today, or Coming up when any of them is on another day.
 */
@Composable
internal fun UpNextCard(sources: List<CalendarSource>?, cache: List<CalendarCache>, onOpen: () -> Unit) {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = LocalDateTime.now() } }
    val on = sources.orEmpty().filter { it.enabled }.associateBy { it.id }
    val events = UpNext.events(cache.filter { it.id in on || it.id == AppEvents.CAL_ID }.flatMap { it.events }, now)
    if (events.isEmpty()) return
    val shape = RoundedCornerShape(16.dp)
    SectionLabel(if (events.all { !it.start.toLocalDate().isAfter(now.toLocalDate()) }) "Today" else "Coming up", "Calendar ›", onOpen)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Surface1).border(1.dp, Outline, shape)
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        events.forEachIndexed { i, e ->
            if (i > 0) HorizontalDivider(color = Outline)
            val (a, b) = UpNext.whenLines(e, now)
            val colour = if (e.calendarId == AppEvents.CAL_ID) hexColour(AppEvents.COLOUR) else on[e.calendarId]?.let { hexColour(it.colour) } ?: Primary
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable(onClick = onOpen).padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(Modifier.width(58.dp)) {
                    Text(a, fontSize = TextCaption, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, maxLines = 1)
                    Text(b, fontSize = TextCaption, color = Muted, fontFamily = FontFamily.Monospace, maxLines = 1)
                }
                Box(Modifier.width(3.dp).fillMaxHeight().clip(CircleShape).background(colour).clearAndSetSemantics { })
                Column(Modifier.weight(1f)) {
                    Text(e.title.ifBlank { "(no title)" }, fontSize = TextSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    e.location?.let { Text("📍 $it", fontSize = TextCaption, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                if (i == 0) UpNext.soon(e, now)?.let { Text(it, fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Green, maxLines = 1) }
            }
        }
    }
}

/** A kit for the chips and tiles: carry kits (Pocket, Backpack) and list kits (Packing, Car, Go bag). */
internal data class KitChip(val name: String, val emoji: String, val note: String?, val items: Int = 0)

/** Carry kits first, then list kits; a pouch shows inside its bag, not here. Call off the main thread. */
internal fun loadKitChips(v: Vault, today: LocalDate = LocalDate.now()): List<KitChip> {
    val lists = runCatching { PackLists.loadAll(v) }.getOrDefault(emptyList())
    return Kits.loadAll(v).map { KitChip(it.name, it.emoji, null, it.always.size) } +
        lists.filter { it.inside == null }.map { KitChip(it.name, it.emoji, DeckPad.listNote(it, lists, today), it.items.size) }
}

@Composable
internal fun rememberKitChips(vault: Uri?, refresh: Int): List<KitChip> {
    val ctx = LocalContext.current
    var chips by remember { mutableStateOf<List<KitChip>>(emptyList()) }
    LaunchedEffect(vault, refresh) {
        val uri = vault ?: return@LaunchedEffect
        chips = runCatching { VaultMirror.load<List<KitChip>>(ctx, uri, { chips = it }) { v -> loadKitChips(v) } }.getOrDefault(chips)
    }
    return chips
}

/** The kits the Deck row shows: the ones picked in Edit, in that order, else the first four. At most four. */
internal fun deckKitsShown(chips: List<KitChip>, picked: List<String>): List<KitChip> {
    val byName = chips.associateBy { it.name.lowercase() }
    val chosen = picked.mapNotNull { byName[it.lowercase()] }
    return (if (chosen.isEmpty()) chips else chosen).take(4)
}

/**
 * The Deck's kits row (kits-swipe-v1): one full-width card per kit, swipe sideways, dots underneath. Tap a card and
 * Launch Pad opens on that kit. ✎ Edit chooses up to four and their order.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DeckKitsRow(chips: List<KitChip>, picked: List<String>, onOpen: (String) -> Unit, onEdit: () -> Unit) {
    if (chips.isEmpty()) return
    val shown = deckKitsShown(chips, picked)
    SectionLabel("Kits", "✎ Edit", onEdit)
    val state = rememberPagerState { shown.size }
    HorizontalPager(state, contentPadding = PaddingValues(end = if (shown.size > 1) 64.dp else 0.dp), pageSpacing = 10.dp) { i ->
        val c = shown[i]
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(Color(0xFF1C2236), Surface1)))
                .border(1.dp, Outline, RoundedCornerShape(18.dp)).clickable { onOpen(c.name) }.padding(horizontal = 14.dp, vertical = 13.dp)
        ) {
            Text("${c.emoji} ${c.name}", fontSize = TextTitle, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(c.note ?: "${c.items} items", fontSize = TextCaption, color = Muted, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
        }
    }
    if (shown.size > 1) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
        shown.indices.forEach { i ->
            Box(Modifier.padding(horizontal = 3.dp).height(6.dp).width(if (i == state.currentPage) 16.dp else 6.dp).clip(CircleShape)
                .background(if (i == state.currentPage) Primary else Outline))
        }
    }
}

/** Edit kits: tick up to four, move them with the arrows. Everything else stays in Hangar and Launch Pad. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeckKitsSheet(chips: List<KitChip>, picked: List<String>, onSave: (List<String>) -> Unit, onDismiss: () -> Unit) {
    val start = deckKitsShown(chips, picked).map { it.name }
    var on by remember { mutableStateOf(start) }
    val rest = chips.map { it.name }.filter { n -> on.none { it.equals(n, true) } }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Surface1) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Kits on the Deck", fontSize = TextTitle, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("Done", color = Primary, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { onSave(on); onDismiss() }.padding(8.dp))
            }
            Text("Pick up to 4 · ${on.size} of 4 chosen", fontSize = TextCaption, color = Muted, modifier = Modifier.padding(bottom = 10.dp))
            on.forEachIndexed { i, n ->
                val c = chips.firstOrNull { it.name == n }
                Row(Modifier.fillMaxWidth().padding(bottom = 7.dp).clip(RoundedCornerShape(13.dp)).background(Bg).border(1.dp, Outline, RoundedCornerShape(13.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${c?.emoji.orEmpty()} $n", fontSize = TextBody, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("▲", color = if (i > 0) Primary else Outline, modifier = Modifier.clickable(enabled = i > 0) { on = on.toMutableList().also { it.add(i - 1, it.removeAt(i)) } }.padding(10.dp))
                    Text("▼", color = if (i < on.lastIndex) Primary else Outline, modifier = Modifier.clickable(enabled = i < on.lastIndex) { on = on.toMutableList().also { it.add(i + 1, it.removeAt(i)) } }.padding(10.dp))
                    Text("×", color = Muted, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(enabled = on.size > 1) { on = on - n }.padding(10.dp))
                }
            }
            rest.forEach { n ->
                val c = chips.firstOrNull { it.name == n }
                Row(Modifier.fillMaxWidth().padding(bottom = 7.dp).clip(RoundedCornerShape(13.dp)).border(1.dp, Outline, RoundedCornerShape(13.dp))
                    .clickable(enabled = on.size < 4) { on = on + n }.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${c?.emoji.orEmpty()} $n", fontSize = TextBody, color = Muted, modifier = Modifier.weight(1f))
                    Text(if (on.size < 4) "＋" else "", color = Primary, fontWeight = FontWeight.Bold)
                }
            }
            Text(if (on.size >= 4 && rest.isNotEmpty()) "Take one off to make room." else "New kits are added on Launch Pad.", fontSize = TextCaption, color = Muted, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** Hangar's kits, as chips under the tools (daily-flow-v2), then ＋ New. A kit that needs you has a dot. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HangarKitChips(chips: List<KitChip>, onOpen: (String?) -> Unit) {
    Box(Modifier.padding(top = 16.dp, start = 2.dp, bottom = 9.dp)) { GroupLabel("Kits") }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        chips.forEach { c ->
            Row(
                Modifier.clip(CircleShape).background(Surface1).border(1.dp, Outline, CircleShape).clickable { onOpen(c.name) }
                    .padding(horizontal = 13.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("${c.emoji} ${c.name}", fontSize = TextSmall, maxLines = 1)
                if (c.note != null) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(Green))
                    Text(c.note, fontSize = TextCaption, color = Muted, maxLines = 1)
                }
            }
        }
        Text("＋ New", fontSize = TextSmall, color = Primary, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(CircleShape).background(PrimaryTint).border(1.dp, Primary, CircleShape).clickable { onOpen(null) }.padding(horizontal = 13.dp, vertical = 9.dp))
    }
}
