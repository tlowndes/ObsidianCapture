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

// deck-pads-calendar-v1: the Pad card (Launch Pad in the morning, Night Pad at night), Up next and the kits row.

private val LaunchTop = Color(0xFF2C2414)
private val LaunchEdge = Color(0xFF5E4A26)
private val NightTop = Color(0xFF231F3D)
private val NightEdge = Color(0xFF4A4180)
private val BarBg = Color(0xFF2A3040)

/** Everything the Pad card reads: which pad, its trip and the kits. */
private data class PadData(val pad: DeckPad.Pad?, val trip: Trip?, val kits: List<Kit>)

/**
 * The Pad card under the weather: Launch Pad from waking until you leave (or noon), Night Pad from 7pm. One button
 * ticks the next item, Skip passes it for today, and Open goes to the full page. Ticks are the same ones the pages use.
 */
@Composable
internal fun DeckPadCard(vault: Uri?, prefs: AppPrefs, refresh: Int, onLaunch: () -> Unit, onNight: () -> Unit) {
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val tools = remember(refresh) { Hangar.parse(prefs.hangarTools).orEmpty() }
    val launchOn = HangarTool.LAUNCH_PAD in tools
    val nightOn = HangarTool.NIGHT_PAD in tools
    if (!launchOn && !nightOn) return
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = LocalDateTime.now() } }
    val evening = now.hour >= NightPad.FROM_HOUR
    var data by remember { mutableStateOf<PadData?>(null) }
    var tickRev by remember { mutableIntStateOf(0) }
    // Read again when the evening starts, so the card swaps from Launch Pad's trip to tomorrow's.
    LaunchedEffect(vault, refresh, evening) {
        val uri = vault ?: return@LaunchedEffect
        data = withContext(Dispatchers.IO) {
            runCatching {
                val v = MirrorVault(appVault(ctx, uri), VaultMirror.dir(ctx)) // reads each kit note once
                val at = LocalDateTime.now()
                if (at.hour >= NightPad.FROM_HOUR) {
                    if (!nightOn) PadData(null, null, emptyList()) else PadData(DeckPad.Pad.NIGHT, NightLoader.load(ctx, v, at), Kits.loadAll(v))
                } else if (!launchOn || at.hour < DeckPad.LAUNCH_FROM) PadData(null, null, emptyList())
                else TripLoader.load(ctx, v, at).let { t -> PadData(DeckPad.which(at, LaunchPad.leaveBy(t), launchOn, nightOn), t, Kits.loadAll(v)) }
            }.getOrNull()
        }
    }
    val d = data ?: return
    val t = d.trip ?: return
    val pad = DeckPad.which(now, LaunchPad.leaveBy(t).takeIf { d.pad == DeckPad.Pad.LAUNCH }, launchOn, nightOn)?.takeIf { it == d.pad } ?: return

    when (pad) {
        DeckPad.Pad.LAUNCH -> {
            val ticked = remember(tickRev, refresh) { prefs.launchTicks + prefs.packedLastNight }
            val skipped = remember(tickRev, refresh) { prefs.launchSkips }
            val timing = LaunchPad.timing(t, now)
            val late = timing.lateBy > 0
            val on = prefs.launchKitsOn
            val active = Kits.active(d.kits, t, on, prefs.launchKitsOff)
            val packs = Kits.packs(active, t, on).map { if (late) it.copy(items = LaunchPad.essentials(it.items)) else it }
            val items = packs.flatMap { it.items }
            val live = items.filter { it.name !in skipped }
            val got = live.count { it.name in ticked }
            val next = live.firstOrNull { it.name !in ticked }
            val extra = items.firstOrNull { it.reason != null && it.name !in ticked }
            PadFrame(
                label = "↗ LAUNCH PAD", colour = Amber, top = LaunchTop, edge = LaunchEdge, onOpen = onLaunch,
                headline = if (next == null && live.isNotEmpty()) "✓ Ready to go" else DeckPad.launchHeadline(timing),
                meta = "$got of ${live.size} grabbed", chips = packs.map { "${it.kit.emoji} ${it.kit.name}" },
                done = got, total = live.size,
                button = next?.let { "✓ Got ${it.name.lowercase(Locale.UK)}" },
                side = extra?.takeIf { it != next }?.let { "${it.emoji} +${it.name} · ${it.reason}" },
                onButton = {
                    val n = next ?: return@PadFrame
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    prefs.launchTicks = prefs.launchTicks + n.name; DoorInkSend.soon(ctx); tickRev++
                },
                onSkip = {
                    val n = next ?: return@PadFrame
                    prefs.launchSkips = prefs.launchSkips + n.name; tickRev++
                },
            )
        }
        DeckPad.Pad.NIGHT -> {
            val ticked = remember(tickRev, refresh) { prefs.nightTicks }
            val items = NightPad.items(d.kits, t)
            if (items.isEmpty()) return
            val left = items.filter { it.item.name !in ticked }
            val next = left.firstOrNull()
            PadFrame(
                label = "☾ NIGHT PAD", colour = Violet, top = NightTop, edge = NightEdge, onOpen = onNight,
                headline = if (next == null) "✓ All set for tomorrow" else "${left.size} left for tonight",
                meta = if (next == null) (t.title?.let { "Ready for $it" } ?: "Charged up") else left.take(3).joinToString(" · ") { "${it.item.emoji} ${it.item.name}" },
                chips = left.mapNotNull { it.kit }.distinct(),
                done = items.size - left.size, total = items.size,
                button = next?.let { "✓ " + DeckPad.nightVerb(it).replaceFirstChar { c -> c.uppercase() } },
                side = null,
                onButton = {
                    val n = next ?: return@PadFrame
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    prefs.nightTicks = prefs.nightTicks + n.item.name
                    if (n.group == KitGroup.BAG) prefs.nightBag = prefs.nightBag + n.item.name
                    tickRev++
                },
                // Night Pad has no skip list of its own, so Skip ticks it off for tonight without packing it.
                onSkip = {
                    val n = next ?: return@PadFrame
                    prefs.nightTicks = prefs.nightTicks + n.item.name; tickRev++
                },
            )
        }
    }
}

@Composable
private fun PadFrame(
    label: String, colour: Color, top: Color, edge: Color, onOpen: () -> Unit,
    headline: String, meta: String, chips: List<String>, done: Int, total: Int,
    button: String?, side: String?, onButton: () -> Unit, onSkip: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(shape).background(Brush.linearGradient(listOf(top, Surface1)))
            .border(1.dp, edge, shape).clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 11.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = colour, fontSize = 11.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.5.sp, maxLines = 1, modifier = Modifier.weight(1f))
            Text("Open ›", color = colour, fontSize = 12.5.sp, modifier = Modifier.clip(CircleShape).clickable(onClick = onOpen).padding(horizontal = 4.dp, vertical = 2.dp))
        }
        Text(headline, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(meta, color = Color(0xFFC6CCD9), fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            chips.take(2).forEach { c ->
                Text(c, color = colour, fontSize = 11.5.sp, maxLines = 1,
                    modifier = Modifier.border(1.dp, edge, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp))
            }
        }
        if (total > 0) Box(Modifier.padding(vertical = 9.dp).fillMaxWidth().height(5.dp).clip(CircleShape).background(BarBg)) {
            Box(Modifier.fillMaxWidth(done.toFloat() / total).height(5.dp).clip(CircleShape).background(colour))
        }
        if (button != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(button, color = OnPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).clip(CircleShape).background(colour).clickable(onClick = onButton).padding(horizontal = 11.dp, vertical = 6.dp))
            Text("Skip", fontSize = 12.5.sp, color = TextMain,
                modifier = Modifier.clip(CircleShape).border(1.dp, Outline, CircleShape).clickable(onClick = onSkip).padding(horizontal = 11.dp, vertical = 6.dp))
            if (side != null) Text(side, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        }
    }
}

/**
 * Up next: the next three calendar events across the coming week (Proton and the app's own), soonest first. Today's
 * show the time, later ones the day. The first gets "in 50m" when it's under two hours away. No events, no card.
 */
@Composable
internal fun UpNextCard(sources: List<CalendarSource>?, cache: List<CalendarCache>, onOpen: () -> Unit) {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = LocalDateTime.now() } }
    val on = sources.orEmpty().filter { it.enabled }.associateBy { it.id }
    val events = UpNext.events(cache.filter { it.id in on || it.id == AppEvents.CAL_ID }.flatMap { it.events }, now)
    if (events.isEmpty()) return
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(shape).background(Surface1).border(1.dp, Outline, shape)
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("CALENDAR", color = Primary, fontSize = 11.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.5.sp, modifier = Modifier.weight(1f))
            Text("Calendar ›", color = Primary, fontSize = 12.5.sp, modifier = Modifier.clip(CircleShape).clickable(onClick = onOpen).padding(horizontal = 4.dp, vertical = 2.dp))
        }
        events.forEachIndexed { i, e ->
            if (i > 0) HorizontalDivider(color = Outline)
            val (a, b) = UpNext.whenLines(e, now)
            val colour = if (e.calendarId == AppEvents.CAL_ID) hexColour(AppEvents.COLOUR) else on[e.calendarId]?.let { hexColour(it.colour) } ?: Primary
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable(onClick = onOpen).padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(Modifier.width(58.dp)) {
                    Text(a, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, maxLines = 1)
                    Text(b, fontSize = 10.5.sp, color = Muted, fontFamily = FontFamily.Monospace, maxLines = 1)
                }
                Box(Modifier.width(3.dp).fillMaxHeight().clip(CircleShape).background(colour).clearAndSetSemantics { })
                Column(Modifier.weight(1f)) {
                    Text(e.title.ifBlank { "(no title)" }, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    e.location?.let { Text("📍 $it", fontSize = 11.5.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                if (i == 0) UpNext.soon(e, now)?.let { Text(it, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Green, maxLines = 1) }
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
    HorizontalPager(state, contentPadding = PaddingValues(end = if (shown.size > 1) 26.dp else 0.dp), pageSpacing = 10.dp) { i ->
        val c = shown[i]
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(Color(0xFF1C2236), Surface1)))
                .border(1.dp, Outline, RoundedCornerShape(18.dp)).clickable { onOpen(c.name) }.padding(horizontal = 14.dp, vertical = 13.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${c.emoji} ${c.name}", fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
                Text("${i + 1} / ${shown.size}", fontSize = 11.sp, color = Muted, fontFamily = FontFamily.Monospace)
            }
            Text(c.note ?: "${c.items} items", fontSize = 12.5.sp, color = Muted, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
            Text("Open kit ›", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Primary, modifier = Modifier.padding(top = 10.dp))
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
                Text("Kits on the Deck", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("Done", color = Primary, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { onSave(on); onDismiss() }.padding(8.dp))
            }
            Text("Pick up to 4 · ${on.size} of 4 chosen", fontSize = 12.5.sp, color = Muted, modifier = Modifier.padding(bottom = 10.dp))
            on.forEachIndexed { i, n ->
                val c = chips.firstOrNull { it.name == n }
                Row(Modifier.fillMaxWidth().padding(bottom = 7.dp).clip(RoundedCornerShape(13.dp)).background(Bg).border(1.dp, Outline, RoundedCornerShape(13.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${c?.emoji.orEmpty()} $n", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("▲", color = if (i > 0) Primary else Outline, modifier = Modifier.clickable(enabled = i > 0) { on = on.toMutableList().also { it.add(i - 1, it.removeAt(i)) } }.padding(10.dp))
                    Text("▼", color = if (i < on.lastIndex) Primary else Outline, modifier = Modifier.clickable(enabled = i < on.lastIndex) { on = on.toMutableList().also { it.add(i + 1, it.removeAt(i)) } }.padding(10.dp))
                    Text("✓", color = Primary, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(enabled = on.size > 1) { on = on - n }.padding(10.dp))
                }
            }
            rest.forEach { n ->
                val c = chips.firstOrNull { it.name == n }
                Row(Modifier.fillMaxWidth().padding(bottom = 7.dp).clip(RoundedCornerShape(13.dp)).border(1.dp, Outline, RoundedCornerShape(13.dp))
                    .clickable(enabled = on.size < 4) { on = on + n }.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${c?.emoji.orEmpty()} $n", fontSize = 14.sp, color = Muted, modifier = Modifier.weight(1f))
                    Text(if (on.size < 4) "＋" else "", color = Primary, fontWeight = FontWeight.Bold)
                }
            }
            Text(if (on.size >= 4 && rest.isNotEmpty()) "Untick one to make room." else "New kits are added on Launch Pad.", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** Hangar's Kits row: a tile per kit, three to a row like the tools, then ＋ New kit. A kit that needs you has a dot. */
@Composable
internal fun HangarKitTiles(chips: List<KitChip>, onOpen: (String?) -> Unit) {
    if (chips.isEmpty()) return
    Box(Modifier.padding(top = 12.dp, start = 2.dp, bottom = 7.dp)) { GroupLabel("Kits") }
    val cells: List<KitChip?> = chips + null
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        cells.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { c ->
                    Box(Modifier.weight(1f)) {
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (c == null) Color.Transparent else Surface1)
                                .border(1.dp, Outline, RoundedCornerShape(14.dp)).clickable { onOpen(c?.name) }
                                .padding(horizontal = 6.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(c?.emoji ?: "＋", fontSize = 20.sp, color = if (c == null) Primary else TextMain, modifier = Modifier.clearAndSetSemantics { })
                            Text(c?.name ?: "New kit", fontSize = 13.sp, color = if (c == null) Primary else TextMain, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                            Text(c?.note ?: " ", fontSize = 11.sp, color = Muted, maxLines = 1)
                        }
                        if (c?.note != null) Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(7.dp).clip(CircleShape).background(Green))
                    }
                }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}
