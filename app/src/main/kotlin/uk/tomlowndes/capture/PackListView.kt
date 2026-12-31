package uk.tomlowndes.capture

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Which item the edit sheet is for: [at] is (section, index) for an existing one, null for a new one. */
private data class PackEdit(val at: Pair<Int, Int>?, val item: PackItem?, val section: String)

/** What ⋯ can ask of the open list. */
internal enum class PackAsk { NIGHTS, EDIT, REPACK }

/**
 * A packing or check list, in Launch Pad's shape (launch-pad-declutter-v1): what's left by type, with what's done or
 * skipped folded under each. Tap to tick, swipe left to skip, hold to edit. Nights, Repack and editing come from ⋯ as
 * [ask]; the big button only turns up once everything is in.
 */
@Composable
internal fun PackListView(
    p: PackList, lists: List<PackList>, plain: Boolean, ask: PackAsk?, onAsked: () -> Unit, onPrint: (ListDoc) -> Unit,
    onOpen: (String) -> Unit, save: (List<PackList>) -> Unit,
) {
    val today = LocalDate.now()
    var edit by remember { mutableStateOf<PackEdit?>(null) }
    var editing by remember(p.name) { mutableStateOf(false) }
    var repacking by remember { mutableStateOf(false) }
    var nights by remember { mutableStateOf(false) }
    // Sections whose done rows are showing.
    var open by remember(p.name) { mutableStateOf(emptySet<String>()) }
    val undo = remember(p.name) { UndoSlot() }
    LaunchedEffect(ask) {
        when (ask) {
            PackAsk.NIGHTS -> nights = true
            PackAsk.EDIT -> editing = true
            PackAsk.REPACK -> repacking = true
            null -> return@LaunchedEffect
        }
        onAsked()
    }
    val now by rememberUpdatedState(p)
    fun back(name: String, si: Int, ii: Int, was: PackItem) { if (now.name == name) save(listOf(PackLists.setMark(now, si, ii, was))) }
    val pack = p.kind == PackKind.PACK
    val count = PackLists.count(p, lists)
    val left = count.total - count.done
    val doneWord = if (pack) "packed" else "checked"

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                val sub = listOfNotNull(
                    p.inside?.let { "In the $it" }, if (pack) "${p.nights} night" + (if (p.nights == 1) "" else "s") else null,
                    if (count.full) "all $doneWord ✓" else if (pack) "$left left to pack" else "$left left to check",
                    if (!pack) p.checked?.let { "last done ${it.format(DateTimeFormatter.ofPattern("d MMM", Locale.UK))}" } else null,
                ).joinToString(" · ").replaceFirstChar { it.titlecase(Locale.UK) }
                Text(if (editing) "Tap an item to change it" else sub, color = if (count.full && !editing) Green else Muted, fontSize = TextBody, modifier = Modifier.weight(1f).padding(start = 4.dp))
                if (editing) Text("Done", color = Primary, fontSize = TextBody, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).clickable { editing = false }.padding(horizontal = 8.dp, vertical = 10.dp))
            }
            p.sections.forEachIndexed { si, s ->
                val rows = s.items.withIndex().toList()
                val gone = if (editing) emptyList() else rows.filter { (_, i) -> i.skipped || PackLists.isDone(i, lists) }
                val live = rows - gone.toSet()
                if (rows.isEmpty() && !editing) return@forEachIndexed
                val line = if (plain) Outline else PadLine
                @Composable fun row(ii: Int, item: PackItem) {
                    val child = PackLists.linked(item, lists)
                    PackRow(item, p.nights, PackLists.isDone(item, lists), plain, editing, end = child?.let { "${PackLists.count(it, lists)} ›" },
                        onTap = {
                            when {
                                editing -> edit = PackEdit(si to ii, item, s.title)
                                child != null -> onOpen(child.name)
                                else -> {
                                    val was = item
                                    save(listOf(PackLists.toggle(p, si, ii)))
                                    undo.show("${item.name} ${if (item.done || item.skipped) "put back" else doneWord}") { back(p.name, si, ii, was) }
                                }
                            }
                        },
                        onSkip = { save(listOf(PackLists.skip(p, si, ii))); undo.show("${item.name} ${if (item.skipped) "put back" else "skipped"}") { back(p.name, si, ii, item) } },
                        onEdit = { edit = PackEdit(si to ii, item, s.title) })
                }
                val body: @Composable ColumnScope.() -> Unit = {
                    if (plain) Text(s.title, color = Muted, fontSize = TextSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)) else PadHeading(s.title)
                    live.forEachIndexed { n, (ii, item) -> if (n > 0) HorizontalDivider(color = line); row(ii, item) }
                    if (gone.isNotEmpty()) {
                        val skips = gone.count { it.value.skipped }
                        val shown = s.title in open
                        if (live.isNotEmpty()) HorizontalDivider(color = line)
                        FoldRow(listOfNotNull("${gone.size - skips} $doneWord".takeIf { gone.size > skips }, "$skips skipped".takeIf { skips > 0 }).joinToString(" · "),
                            shown, ink = if (plain) Muted else PadSoft) { open = if (shown) open - s.title else open + s.title }
                        if (shown) gone.forEach { (ii, item) -> HorizontalDivider(color = line); row(ii, item) }
                    }
                    if (editing) {
                        if (live.isNotEmpty()) HorizontalDivider(color = line)
                        Text("＋ Add item", color = if (plain) Primary else PadInk, fontSize = TextBody, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.fillMaxWidth().clickable { edit = PackEdit(null, null, s.title) }.padding(vertical = 12.dp))
                    }
                }
                if (plain) ListCard { Column(Modifier.padding(horizontal = 14.dp), content = body) } else PadCard(Modifier.padding(bottom = 10.dp), content = body)
            }
            if (p.items.isEmpty() && !editing) Text("＋ Add the first item", color = Primary, fontSize = TextBody, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(4.dp).clickable { edit = PackEdit(null, null, p.sections.firstOrNull()?.title ?: "Things") }.padding(vertical = 10.dp))
        }
        UndoLine(undo)
        if (count.full && !editing) Row(Modifier.padding(bottom = 14.dp)) {
            if (pack) Pill("↺ Repack for next time", true, Modifier.weight(1f)) { undo.clear(); repacking = true }
            else Pill("✓ Mark checked", true, Modifier.weight(1f)) { undo.clear(); save(listOf(PackLists.markChecked(p, today))) }
        }
    }

    edit?.let { e ->
        PackItemSheet(e, p.sections.map { it.title }, onDismiss = { edit = null },
            onDelete = { edit = null; undo.clear(); e.at?.let { (s, i) -> save(listOf(PackLists.removeItem(p, s, i))) } },
            onSave = { item, section -> edit = null; undo.clear(); save(listOf(PackLists.putItem(p, item, section, e.at))) })
    }
    if (nights) NightsSheet(p.nights, onDismiss = { nights = false }) { save(listOf(p.copy(nights = it))) }
    if (repacking) RepackSheet(p, onDismiss = { repacking = false }) { next, print ->
        repacking = false
        undo.clear()
        val kids = PackLists.children(p, lists).map { PackLists.repack(it, it.nights, today) }
        val fresh = PackLists.repack(p, next, today)
        save(listOf(fresh) + kids)
        if (print) onPrint(PackLists.printDoc(fresh, lists.map { l -> kids.firstOrNull { it.name == l.name } ?: l }, today))
    }
}

/** How many nights the per-day items are for. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NightsSheet(nights: Int, onDismiss: () -> Unit, onChange: (Int) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Bg) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 28.dp)) {
            Text("How long are you staying?", fontSize = TextTitle, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
            NightsRow("Staying", nights, onChange)
        }
    }
}

@Composable
private fun Pill(text: String, main: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Text(text, color = if (main) Color(0xFF1B1404) else TextMain, fontSize = TextBody, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        modifier = modifier.clip(CircleShape).let { if (main) it.background(Amber) else it.border(1.dp, Outline, CircleShape) }
            .clickable(onClick = onClick).padding(vertical = 13.dp))
}

@Composable
private fun NightsRow(label: String, nights: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(Surface1).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("🌙  $label", fontSize = TextBody, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Step("−") { onChange((nights - 1).coerceAtLeast(1)) }
        Text("$nights", color = Amber, fontSize = TextTitle, fontWeight = FontWeight.Bold)
        Step("+") { onChange((nights + 1).coerceAtMost(30)) }
        Text("nights", color = Muted, fontSize = TextBody)
    }
}

@Composable
private fun Step(s: String, onClick: () -> Unit) {
    Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).border(1.dp, Outline, RoundedCornerShape(9.dp)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(s, fontSize = TextTitle, fontWeight = FontWeight.Bold)
    }
}

/** One line: the item, ×n for per-day items, and its tick. Swipe left past a bit to skip, hold to edit. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PackRow(item: PackItem, nights: Int, done: Boolean, plain: Boolean, editing: Boolean, end: String?, onTap: () -> Unit, onSkip: () -> Unit, onEdit: () -> Unit) {
    val limit = with(LocalDensity.current) { 84.dp.toPx() }
    val ink = if (plain) TextMain else PadInk
    val soft = if (plain) Muted else PadSoft
    val skip by rememberUpdatedState(onSkip)
    var drag by remember(item) { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxWidth()) {
        if (drag < 0f) Text(if (item.skipped) "Put back" else "⤼ Skip", color = ink, fontSize = TextSmall, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterEnd))
        Row(
            Modifier.fillMaxWidth().offset { IntOffset(drag.roundToInt(), 0) }.background(if (plain) Surface1 else TextMain)
                .pointerInput(item) {
                    detectHorizontalDragGestures(
                        onDragEnd = { if (drag < -limit) skip(); drag = 0f },
                        onDragCancel = { drag = 0f },
                    ) { change, dx -> change.consume(); drag = (drag + dx).coerceIn(-limit * 1.4f, 0f) }
                }
                .combinedClickable(onClick = onTap, onLongClick = onEdit).padding(vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            EmojiCell(item.emoji, soft)
            Text(item.label(nights), fontSize = TextBody, color = if (done || item.skipped) soft else ink, modifier = Modifier.weight(1f),
                textDecoration = if (item.skipped) TextDecoration.LineThrough else null)
            end?.let { Text(it, color = soft, fontSize = TextSmall) }
            if (!editing && !item.skipped && (end == null || done)) {
                SkipSlot(
                    show = !done, onSkip = onSkip,
                    ink = if (plain) Muted else PadSoft,
                    line = if (plain) Outline else PadLine,
                    fill = if (plain) Surface2 else PadSkipFill,
                )
            } else if (!editing) SkipSlot(show = false, onSkip = null, ink = if (plain) Muted else PadSoft, line = if (plain) Outline else PadLine, fill = if (plain) Surface2 else PadSkipFill)
            when {
                editing -> Text("›", color = soft, fontSize = TextBody)
                item.skipped -> Text("Put back", color = if (plain) Amber else PadAmber, fontSize = TextSmall, fontWeight = FontWeight.SemiBold)
                end == null || done -> PadTick(done)
            }
        }
    }
}

/** Add or edit an item (packing-list-v3, 3b): emoji, name, type, per day + spare, skip, delete. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PackItemSheet(e: PackEdit, sections: List<String>, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: (PackItem, String) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var emoji by remember { mutableStateOf(e.item?.emoji?.takeIf { it != "•" } ?: "") }
    var name by remember { mutableStateOf(e.item?.name ?: "") }
    var section by remember { mutableStateOf(e.section) }
    var newSection by remember { mutableStateOf("") }
    var perDay by remember { mutableStateOf(e.item?.perDay ?: false) }
    var spare by remember { mutableStateOf(e.item?.spare ?: 0) }
    var skipped by remember { mutableStateOf(e.item?.skipped ?: false) }
    val target = newSection.trim().ifEmpty { section }
    val ok = name.isNotBlank() && target.isNotBlank()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Surface1) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text(if (e.item == null) "Add item" else "Edit item", fontSize = TextTitle, fontWeight = FontWeight.Bold)
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(emoji, { emoji = it.trim().take(8) }, singleLine = true, modifier = Modifier.width(72.dp),
                    shape = RoundedCornerShape(14.dp), colors = fieldColors(), placeholder = { Text("🙂") })
                OutlinedTextField(name, { name = it }, singleLine = true, modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp), colors = fieldColors(), placeholder = { Text("e.g. T-shirts") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            }
            Text("TYPE", color = Muted, fontSize = TextCaption, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                sections.forEach { s ->
                    val on = s == section && newSection.isBlank()
                    Text(s, fontSize = TextSmall, color = if (on) Primary else Muted, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(CircleShape).background(if (on) PrimaryTint else Surface1).border(1.dp, if (on) Primary else Outline, CircleShape)
                            .clickable { section = s; newSection = "" }.padding(horizontal = 12.dp, vertical = 7.dp))
                }
            }
            OutlinedTextField(newSection, { newSection = it }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                shape = RoundedCornerShape(14.dp), colors = fieldColors(), label = { Text("Or a new type") })
            ToggleRow("Per day", "×nights", perDay) { perDay = it }
            if (perDay) Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Extra spare", fontSize = TextBody, modifier = Modifier.weight(1f))
                Step("−") { spare = (spare - 1).coerceAtLeast(0) }
                Text("+$spare", color = Amber, fontSize = TextBody, fontWeight = FontWeight.Bold)
                Step("+") { spare = (spare + 1).coerceAtMost(9) }
            }
            if (e.item != null) ToggleRow("Skip this pack", "back on Repack", skipped) { skipped = it }
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (e.item != null) Text("Delete", color = Warn, fontSize = TextBody, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(CircleShape).border(1.dp, Outline, CircleShape).clickable(onClick = onDelete).padding(vertical = 13.dp))
                Text("Save", color = if (ok) OnPrimary else Muted, fontSize = TextBody, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(CircleShape).background(if (ok) Primary else Surface2).clickable(enabled = ok) {
                        val base = e.item ?: PackItem("•", "")
                        onSave(base.copy(emoji = emoji.ifBlank { "•" }, name = name.trim(), perDay = perDay, spare = if (perDay) spare else 0,
                            skipped = skipped, done = if (skipped) false else base.done), target.trim())
                    }.padding(vertical = 13.dp))
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, Outline, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = TextBody)
        Text("  · $sub", color = Muted, fontSize = TextCaption, modifier = Modifier.weight(1f))
        Switch(on, onChange, colors = SwitchDefaults.colors(checkedTrackColor = Amber))
    }
}

/** Repack (packing-list-v2, frame 3): nights for the next stay, then clear, or clear and print. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RepackSheet(p: PackList, onDismiss: () -> Unit, onRepack: (nights: Int, print: Boolean) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var nights by remember { mutableStateOf(p.nights) }
    val n = p.items.count { it.done || it.skipped }
    val perDay = p.items.filter { it.perDay }.joinToString(", ") { it.name }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Surface1) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text("Repack?", fontSize = TextTitle, fontWeight = FontWeight.Bold)
            Text("Clears $n tick${if (n == 1) "" else "s"} so you can pack again. Your items stay.", color = Muted, fontSize = TextSmall, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
            GroupLabel("Next stay")
            NightsRow("Nights at next place", nights) { nights = it }
            if (perDay.isNotEmpty()) Text("$perDay become ×$nights.", color = Muted, fontSize = TextCaption, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Repack + print", false, Modifier.weight(1f)) { onRepack(nights, true) }
                Pill("Repack", true, Modifier.weight(1f)) { onRepack(nights, false) }
            }
        }
    }
}

/** The slip preview and the Print button, on the printer saved in Daily Slip. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrintListSheet(doc: ListDoc, snack: SnackbarHostState, onDismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var paper by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(doc) { paper = withContext(Dispatchers.Default) { runCatching { SlipRender.drawList(doc) }.getOrNull() } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Surface1) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text("Print ${doc.title.lowercase(Locale.UK).replaceFirstChar { it.titlecase(Locale.UK) }}", fontSize = TextTitle, fontWeight = FontWeight.Bold)
            Text(doc.sub, color = Muted, fontSize = TextSmall)
            Box(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 120.dp).clip(RoundedCornerShape(6.dp)).background(Color.White).padding(vertical = 10.dp),
                contentAlignment = Alignment.TopCenter) {
                paper?.let { Image(it.asImageBitmap(), "Preview of the slip", Modifier.fillMaxWidth(0.86f), contentScale = ContentScale.FillWidth, filterQuality = FilterQuality.Medium) }
            }
            SlipPrintButton(paper, snack, Modifier.padding(top = 10.dp))
        }
    }
}
