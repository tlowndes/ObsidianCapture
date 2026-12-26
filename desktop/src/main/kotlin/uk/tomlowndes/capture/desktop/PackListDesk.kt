package uk.tomlowndes.capture.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.tomlowndes.capture.PackItem
import uk.tomlowndes.capture.PackKind
import uk.tomlowndes.capture.PackList
import uk.tomlowndes.capture.PackLists
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the list is showing: the list, an item form, or the Repack confirm. */
internal sealed interface PackView {
    data object List : PackView
    data class Edit(val at: Pair<Int, Int>?, val item: PackItem?, val section: String) : PackView
    data object Repack : PackView
}

/**
 * A packing or check list in the Windows Kits dialog (packing-list-v4, frame 5): sections in two columns' worth of
 * rows, click to tick, ⤼ to skip, ✎ to edit; nights, Print and Repack, or Mark checked.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PackListDesk(state: AppState, p: PackList, lists: List<PackList>, view: PackView, setView: (PackView) -> Unit, onOpen: (String) -> Unit) {
    val v = state.vault ?: return
    val today = LocalDate.now()
    fun save(changed: List<PackList>) = write(state, "Couldn't save the list") { changed.forEach { PackLists.save(v, it) } }
    // Undo goes back to the list as it was before the last tick or skip (launch-pad-ticklist-v1).
    var undoTo by remember(p.name) { mutableStateOf<PackList?>(null) }
    fun change(next: PackList) { undoTo = p; save(listOf(next)) }
    val focus = remember { FocusRequester() }
    // Tick list (default) or the old checkbox list, per list (saved on this computer).
    var plain by remember(p.name) { mutableStateOf(p.name in state.prefs.plainKits) }
    fun setStyle(on: Boolean) {
        plain = on
        state.prefs.plainKits = if (on) state.prefs.plainKits + p.name else state.prefs.plainKits - p.name
    }

    when (view) {
        PackView.List -> Column(Modifier.focusRequester(focus).focusable().onPreviewKeyEvent { e ->
            // Ctrl+Z undoes the last tick or skip (launch-pad-ticklist-v1).
            val u = undoTo
            if (u != null && e.type == KeyEventType.KeyDown && e.isCtrlPressed && e.key == Key.Z) { save(listOf(u)); undoTo = null; true } else false
        }) {
            LaunchedEffect(p.name) { runCatching { focus.requestFocus() } }
            p.inside?.let { Sub("Inside the $it") }
            if (p.kind == PackKind.PACK) Nights("Staying", p.nights) { save(listOf(p.copy(nights = it))) }
            val c = PackLists.count(p, lists)
            val stamp = p.checked?.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))
            Text(
                when {
                    c.full -> "All ${c.total} ${if (p.kind == PackKind.PACK) "packed" else "checked"} ✓"
                    p.kind == PackKind.PACK -> "${c.done} of ${c.total} packed" + (stamp?.let { " · last repack $it" } ?: "")
                    else -> "${c.done} of ${c.total} checked · " + (stamp?.let { "last checked $it" } ?: "not checked yet")
                },
                color = if (c.full) TaskGreen else if (PackLists.due(p, today)) Warn else Amber, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp)
            )
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(5.dp).clip(CircleShape).background(Surface2)) {
                Box(Modifier.fillMaxWidth(if (c.total == 0) 0f else c.done / c.total.toFloat()).height(5.dp).clip(CircleShape).background(TaskGreen))
            }
            p.sections.forEachIndexed { si, s ->
                Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp)) {
                    GroupLabel(s.title)
                    Box(Modifier.weight(1f))
                    Text(PackLists.count(s, lists).toString(), color = TaskGreen, fontSize = 12.sp)
                }
                val box: @Composable (@Composable () -> Unit) -> Unit = { c ->
                    if (plain) Column(Modifier.fillMaxWidth()) { c() }
                    else Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PassBg).padding(horizontal = 12.dp, vertical = 6.dp)) { c() }
                }
                box {
                    s.items.forEachIndexed { ii, item ->
                        val child = PackLists.linked(item, lists)
                        ListRow(plain, item, p.nights, lists, child,
                            onClick = { when { child != null -> onOpen(child.name); item.skipped -> change(PackLists.skip(p, si, ii)); else -> change(PackLists.toggle(p, si, ii)) } },
                            onSkip = { change(PackLists.skip(p, si, ii)) },
                            onEdit = { setView(PackView.Edit(si to ii, item, s.title)) })
                    }
                }
                TextAction("＋ Add item") { setView(PackView.Edit(null, null, s.title)) }
            }
            if (p.sections.isEmpty()) TextAction("＋ Add the first item") { setView(PackView.Edit(null, null, "Things")) }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextAction("🖨 Print") { printList(state, p, lists, today) }
                undoTo?.let { prev -> TextAction("↶ Undo", Muted) { save(listOf(prev)); undoTo = null } }
                TextAction(if (plain) "☐ List" else "✓ Tick list", Muted) { setStyle(!plain) }
                Box(Modifier.weight(1f))
                if (p.kind == PackKind.PACK) PrimaryButton("↺ Repack") { setView(PackView.Repack) }
                else PrimaryButton("✓ Mark checked") { save(listOf(PackLists.markChecked(p, today))) }
            }
        }
        is PackView.Edit -> Column {
            var emoji by remember(view) { mutableStateOf(view.item?.emoji?.takeIf { it != "•" } ?: "") }
            var name by remember(view) { mutableStateOf(view.item?.name ?: "") }
            var section by remember(view) { mutableStateOf(view.section) }
            var newSection by remember(view) { mutableStateOf("") }
            var perDay by remember(view) { mutableStateOf(view.item?.perDay ?: false) }
            var spare by remember(view) { mutableStateOf(view.item?.spare ?: 0) }
            var skipped by remember(view) { mutableStateOf(view.item?.skipped ?: false) }
            val target = newSection.trim().ifEmpty { section }
            SmallLabel(if (view.item == null) "Add item" else "Edit item")
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(emoji, { emoji = it.trim().take(8) }, Modifier.width(70.dp), placeholder = "🙂")
                Field(name, { name = it }, Modifier.weight(1f), placeholder = "e.g. T-shirts")
            }
            SmallLabel("Type", Modifier.padding(top = 12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                p.sections.forEach { s -> Chip(s.title, selected = s.title == section && newSection.isBlank(), small = true) { section = s.title; newSection = "" } }
            }
            Field(newSection, { newSection = it }, Modifier.fillMaxWidth().padding(top = 6.dp), placeholder = "Or a new type")
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Toggle(perDay) { perDay = it }; Text("Per day (×nights)", fontSize = 14.sp)
                if (perDay) { Box(Modifier.width(12.dp)); TextAction("−", Muted) { spare = (spare - 1).coerceAtLeast(0) }; Text("+$spare spare", color = Amber, fontSize = 13.sp); TextAction("+", Muted) { spare = (spare + 1).coerceAtMost(9) } }
            }
            if (view.item != null) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Toggle(skipped) { skipped = it }; Text("Skip this pack", fontSize = 14.sp)
            }
            Box(Modifier.padding(top = 16.dp)) {
                DialogButtons({ setView(PackView.List) }, onDelete = view.at?.let { (s, i) -> { save(listOf(PackLists.removeItem(p, s, i))); setView(PackView.List) } }) {
                    PrimaryButton("Save", enabled = name.isNotBlank() && target.isNotBlank()) {
                        val base = view.item ?: PackItem("•", "")
                        val item = base.copy(emoji = emoji.ifBlank { "•" }, name = name.trim(), perDay = perDay, spare = if (perDay) spare else 0,
                            skipped = skipped, done = if (skipped) false else base.done)
                        save(listOf(PackLists.putItem(p, item, target.trim(), view.at)))
                        setView(PackView.List)
                    }
                }
            }
        }
        PackView.Repack -> Column {
            var nights by remember { mutableStateOf(p.nights) }
            Sub("Clears every tick so you can pack again. Your items stay.")
            Nights("Nights at next place", nights) { nights = it }
            fun go(print: Boolean) {
                val kids = PackLists.children(p, lists).map { PackLists.repack(it, it.nights, today) }
                val fresh = PackLists.repack(p, nights, today)
                save(listOf(fresh) + kids)
                if (print) printList(state, fresh, lists.map { l -> kids.firstOrNull { it.name == l.name } ?: l }, today)
                setView(PackView.List)
            }
            Box(Modifier.padding(top = 16.dp)) {
                DialogButtons({ setView(PackView.List) }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextAction("Repack + print") { go(true) }
                        PrimaryButton("Repack") { go(false) }
                    }
                }
            }
        }
    }
}

/** One list row: a tick list line (✓ / —, SKIPPED struck through) or the old checkbox line, by [plain]. */
@Composable
private fun ListRow(plain: Boolean, item: PackItem, nights: Int, lists: List<PackList>, child: PackList?, onClick: () -> Unit, onSkip: () -> Unit, onEdit: () -> Unit) {
    val done = PackLists.isDone(item, lists) && !item.skipped
    val label = (if (item.emoji == "•") "" else item.emoji + "  ") + item.label(nights)
    if (plain) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).hand().clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val box = RoundedCornerShape(6.dp)
        Box(Modifier.size(18.dp).clip(box).let { if (done) it.background(TaskGreen) else it.border(1.5.dp, Outline, box) }, contentAlignment = Alignment.Center) {
            if (done) Text("✓", color = Color(0xFF06210F), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f), color = if (done || item.skipped) Muted else TextMain,
            fontStyle = if (item.skipped) FontStyle.Italic else FontStyle.Normal,
            textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None)
        if (item.skipped) Text("skipped", color = Muted, fontSize = 12.sp)
        else if (item.perDay) Text("1/day", color = Amber, fontSize = 12.sp)
        child?.let { Text("${PackLists.count(it, lists)} ›", color = Muted, fontSize = 12.sp) }
        SkipChip(if (item.skipped) "Put back" else "Skip", Muted, onSkip)
        TextAction("✎", Muted, onClick = onEdit)
    } else Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).hand().clickable(onClick = onClick).padding(horizontal = 2.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f),
            color = if (done || item.skipped) PassInk.copy(alpha = 0.5f) else PassInk,
            fontStyle = if (item.skipped) FontStyle.Italic else FontStyle.Normal,
            textDecoration = if (item.skipped) TextDecoration.LineThrough else TextDecoration.None)
        if (item.skipped) Text("SKIPPED", color = PassAmber, fontSize = 10.sp)
        else if (item.perDay) Text("1/day", color = PassAmber, fontSize = 12.sp)
        child?.let { Text("${PackLists.count(it, lists)} ›", color = PassInk.copy(alpha = 0.6f), fontSize = 12.sp) }
        SkipChip(if (item.skipped) "Put back" else "Skip", PassInk.copy(alpha = 0.7f), onSkip)
        Text(if (item.skipped) "–" else if (done) "✓" else "—", color = PassInk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        TextAction("✎", PassInk.copy(alpha = 0.6f), onClick = onEdit)
    }
}

@Composable
private fun Nights(label: String, nights: Int, onChange: (Int) -> Unit) {
    Row(Modifier.padding(top = 8.dp).clip(RoundedCornerShape(12.dp)).background(Surface1).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("🌙  $label", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        TextAction("−", Muted) { onChange((nights - 1).coerceAtLeast(1)) }
        Text("$nights", color = Amber, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        TextAction("+", Muted) { onChange((nights + 1).coerceAtMost(30)) }
        Text("nights", color = Muted, fontSize = 13.sp)
    }
}

/** Draws the list slip and sends it to the saved printer. */
private fun printList(state: AppState, p: PackList, lists: List<PackList>, today: LocalDate) {
    state.scope.launch {
        val img = withContext(Dispatchers.Default) { runCatching { DesktopSlip.drawList(PackLists.printDoc(p, lists, today)) }.getOrNull() }
            ?: return@launch state.say("Couldn't draw the slip")
        if (!printImage(state, img) {}) state.say("Pick a printer in Print first")
    }
}

internal val PassBg = Color(0xFFE7ECF5)
internal val PassInk = Color(0xFF0D1630)
internal val PassAmber = Color(0xFFB26B00)

@Composable
private fun SkipChip(label: String, ink: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(999.dp)
    Text(
        label, color = ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(shape).border(1.dp, ink.copy(alpha = 0.35f), shape).hand().clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    )
}
