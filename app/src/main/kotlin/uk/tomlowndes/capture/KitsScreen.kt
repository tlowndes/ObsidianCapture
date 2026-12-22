package uk.tomlowndes.capture

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the add/edit sheet is open for: a new item in [slot], or the existing [item] at [slot]. */
private data class ItemEdit(val slot: KitSlot, val item: KitItem? = null)

/**
 * Launch Pad or Night Pad with its kits (launch-pad-declutter-v1). The page's name is the switcher: tap it for every
 * kit, or swipe. Each kit is one list, edited in the app and saved straight to its note; ⋯ holds the rest.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun KitsView(
    vault: Uri?, snack: SnackbarHostState, start: String? = null, startNew: Boolean = false,
    /** The pad's name, and its own first page: [homeTitle] with [homeState] in the switcher and [homeMenu] behind ⋯. */
    pad: String, homeTitle: String, homeIcon: String, homeState: String, homeMenu: List<PadAction>,
    onBack: () -> Unit, onChanged: () -> Unit = {}, home: @Composable () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var kits by remember { mutableStateOf<List<Kit>?>(null) }
    var lists by remember { mutableStateOf<List<PackList>>(emptyList()) }
    val pending = remember { mutableMapOf<String, PackList>() }
    val writeLock = remember { Mutex() }
    var pick by remember { mutableStateOf(start) }
    var reload by remember { mutableIntStateOf(0) }
    var edit by remember { mutableStateOf<ItemEdit?>(null) }
    var addTrigger by remember { mutableStateOf(false) }
    var newKit by remember { mutableStateOf(startNew) }
    var switching by remember { mutableStateOf(false) }
    var comesFor by remember { mutableStateOf(false) }
    // What ⋯ asked the open list to do.
    var ask by remember { mutableStateOf<PackAsk?>(null) }
    var plainKits by remember { mutableStateOf(AppPrefs(ctx).plainKits) }
    var printing by remember { mutableStateOf<ListDoc?>(null) }
    var deleting by remember { mutableStateOf<Kit?>(null) }

    LaunchedEffect(vault, reload) {
        val uri = vault ?: return@LaunchedEffect
        // The saved copy first, so the kits show at once; the vault read then replaces it.
        runCatching { VaultMirror.load<Pair<List<Kit>, List<PackList>>>(ctx, uri, { kits = it.first; lists = it.second }) { v -> Kits.loadAll(v) to PackLists.loadAll(v) } }
            .onSuccess { kits = it.first; lists = it.second }.onFailure { snack.showSnackbar("Couldn't read your kits: ${it.message}") }
    }

    /** Saves changed kits, then reloads. */
    fun save(vararg changed: Kit) {
        val uri = vault ?: return
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { val v = appVault(ctx, uri); changed.forEach { Kits.save(v, it) } } }
                .onSuccess { reload++; onChanged() }.onFailure { snack.showSnackbar("Couldn't save: ${it.message}") }
        }
    }

    /** Saves changed list kits (Packing, the pouch, Car, Go bag), then reloads. */
    // Ticks show at once; writes queue behind one lock and only the newest copy of each list is written.
    fun saveLists(changed: List<PackList>) {
        val uri = vault ?: return
        lists = lists.map { l -> changed.firstOrNull { it.name == l.name } ?: l }
        changed.forEach { pending[it.name] = it }
        scope.launch {
            writeLock.withLock {
                val batch = pending.values.toList().also { pending.clear() }
                if (batch.isEmpty()) return@withLock
                withContext(Dispatchers.IO) { runCatching { val v = appVault(ctx, uri); batch.forEach { PackLists.save(v, it) } } }
                    .onSuccess { onChanged() }.onFailure { snack.showSnackbar("Couldn't save: ${it.message}") }
            }
        }
    }

    val all = kits
    if (all.isNullOrEmpty()) { PadHeader(homeTitle, onBack, menu = homeMenu); home(); return }
    val k = all.firstOrNull { it.name == pick } ?: all.first()

    // Pages: the pad itself, then each kit and list. A pouch only has a page while it's open.
    val order: List<String?> = listOf<String?>(null) + all.map { it.name } + lists.filter { it.inside == null || it.name == pick }.map { it.name }
    val pager = rememberPagerState(initialPage = order.indexOf(pick).coerceAtLeast(0)) { order.size }
    val pages by rememberUpdatedState(order)
    // A swipe picks the page it lands on; a pick from anywhere else turns to that page.
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { i -> if (i in pages.indices && pages[i] != pick) pick = pages[i] }
    }
    LaunchedEffect(pick, order) {
        // A kit just made isn't in the list until the reload, so wait for it.
        val target = order.indexOf(pick)
        if (target >= 0 && target != pager.currentPage) pager.scrollToPage(target)
    }

    val today = LocalDate.now()
    val pageKey = order.getOrNull(pager.currentPage)
    val pageList = pageKey?.let { n -> lists.firstOrNull { it.name == n } }
    val pageKit = pageKey?.let { n -> all.firstOrNull { it.name == n } }
    // A pouch goes back to what it was opened from: the list that links it, else the bag it's in.
    val parent = pageList?.takeIf { it.inside != null }?.let { p ->
        lists.firstOrNull { l -> l.items.any { it.link.equals(p.name, true) } }?.name ?: all.firstOrNull { it.name.equals(p.inside, true) }?.name
    }
    BackHandler(enabled = parent != null) { pick = parent }
    PadHeader(
        title = when {
            pageList != null -> "${pageList.emoji} ${pageList.name}"
            pageKit != null -> "${pageKit.emoji} ${pageKit.name}"
            else -> homeTitle
        },
        onBack = { if (parent != null) pick = parent else onBack() },
        onSwitch = { switching = true },
        menu = when {
            pageList != null -> buildList {
                val plain = pageList.name in plainKits
                if (pageList.kind == PackKind.PACK) add(PadAction("🌙 Change nights") { ask = PackAsk.NIGHTS })
                add(PadAction("Add or edit items") { ask = PackAsk.EDIT })
                add(PadAction("🧾 Print") { printing = PackLists.printDoc(pageList, lists, today) })
                if (pageList.kind == PackKind.PACK) add(PadAction("↺ Repack") { ask = PackAsk.REPACK })
                else add(PadAction("✓ Mark checked") { saveLists(listOf(PackLists.markChecked(pageList, today))) })
                add(PadAction(if (plain) "Show on a light card" else "Show as a plain list") {
                    plainKits = if (plain) plainKits - pageList.name else plainKits + pageList.name
                    AppPrefs(ctx).plainKits = plainKits
                })
                add(PadAction("Open in Obsidian ↗") { openKitInObsidian(ctx, vault, pageList.path ?: Kits.path(pageList.name)) })
            }
            pageKit != null -> buildList {
                add(PadAction("🧾 Print") { printing = Kits.printDoc(pageKit, today) })
                add(PadAction("Open in Obsidian ↗") { openKitInObsidian(ctx, vault, pageKit.path ?: Kits.path(pageKit.name)) })
                if (!pageKit.name.equals(Kits.POCKET, true)) add(PadAction("Delete this kit") { deleting = pageKit })
            }
            else -> homeMenu
        },
    )

    // Swiping a list's rows (skip) must not turn the page, so list pages leave the pager alone (kits-swipe).
    HorizontalPager(pager, modifier = Modifier.fillMaxSize(), userScrollEnabled = pageList == null) { index ->
        val key = order.getOrNull(index)
        val shownList = key?.let { n -> lists.firstOrNull { it.name == n } }
        val shownKit = key?.let { n -> all.firstOrNull { it.name == n } }
        when {
            key == null -> home()
            shownList != null -> PackListView(shownList, lists, plain = shownList.name in plainKits, ask = ask.takeIf { shownList.name == pageKey },
                onAsked = { ask = null }, onPrint = { printing = it }, onOpen = { pick = it }, save = ::saveLists)
            shownKit != null -> KitPage(shownKit, lists.filter { it.inside.equals(shownKit.name, true) }, lists,
                onComes = { comesFor = true }, onOpen = { pick = it }, onEdit = { slot, item -> edit = ItemEdit(slot, item) },
                onMove = { from, to -> save(Kits.moveAlways(shownKit, from, to)) })
        }
    }

    if (switching) PadSwitcher(
        pad,
        listOf(PadPlace(null, "$homeIcon $homeTitle", homeState)) + all.map { PadPlace(it.name, "${it.emoji} ${it.name}", Kits.comes(it)) } +
            lists.filter { it.inside == null }.map { PadPlace(it.name, "${it.emoji} ${it.name}", PackLists.state(it, lists, today), nudge = PackLists.due(it, today)) },
        current = pageKey, onDismiss = { switching = false }, onNew = { switching = false; newKit = true },
    ) { switching = false; pick = it }
    if (comesFor) ComesSheet(k, onDismiss = { comesFor = false }, onRemove = { save(Kits.removeTrigger(k, it)) }) { comesFor = false; addTrigger = true }
    printing?.let { d -> PrintListSheet(d, snack) { printing = null } }

    edit?.let { e ->
        ItemSheet(e, k, all, onDismiss = { edit = null },
            onDelete = { edit = null; save(Kits.remove(k, e.slot, e.item!!.name)) },
            onSave = { item, slot, toKit ->
                edit = null
                val old = e.item
                when {
                    toKit != k.name -> {
                        val other = all.first { it.name == toKit }
                        val here = if (old != null) Kits.remove(k, e.slot, old.name) else k
                        save(here, Kits.put(other, item, slot))
                    }
                    old != null -> save(Kits.replace(k, e.slot, old.name, item, slot))
                    else -> save(Kits.put(k, item, slot))
                }
            })
    }
    if (addTrigger) TriggerSheet(onDismiss = { addTrigger = false }) { t -> addTrigger = false; save(Kits.addTrigger(k, t)) }
    if (newKit) NewKitSheet((all.map { it.name } + lists.map { it.name }).map { it.lowercase() }.toSet(), onDismiss = { newKit = false }) { name, emoji ->
        newKit = false
        val uri = vault ?: return@NewKitSheet
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { Kits.create(appVault(ctx, uri), name, emoji) } }
                .onSuccess { pick = it.name; reload++; onChanged() }.onFailure { snack.showSnackbar("Couldn't add the kit: ${it.message}") }
        }
    }
    deleting?.let { d ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${d.name}?") },
            text = { Text("Its note goes from the vault. Obsidian's file recovery can bring it back.") },
            confirmButton = { TextButton(onClick = {
                deleting = null
                val uri = vault ?: return@TextButton
                scope.launch {
                    withContext(Dispatchers.IO) { runCatching { Kits.delete(appVault(ctx, uri), d) } }
                        .onSuccess { pick = null; reload++; onChanged() }.onFailure { snack.showSnackbar("Couldn't delete: ${it.message}") }
                }
            }) { Text("Delete", color = Warn) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep") } },
            containerColor = Surface1,
        )
    }
}

/** A kit as one list: each item once, with a small label for when it's needed. Tap to change it, hold to move it. */
@Composable
private fun KitPage(
    k: Kit, pouches: List<PackList>, lists: List<PackList>, onComes: () -> Unit, onOpen: (String) -> Unit,
    onEdit: (KitSlot, KitItem?) -> Unit, onMove: (Int, Int) -> Unit,
) {
    val lines = Kits.lines(k)
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val u = k.useWhen
                Text(when { u == null -> "Comes on every trip"; u.isEmpty() -> "Comes when you bring it"; else -> "Comes for ${Kits.comes(k)}" },
                    color = Muted, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 4.dp))
                Text("Change", color = Primary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).clickable(onClick = onComes).padding(horizontal = 8.dp, vertical = 10.dp))
            }
            if (lines.isEmpty() && pouches.isEmpty()) Text("Nothing in here yet.", color = Muted, fontSize = 15.sp, modifier = Modifier.padding(start = 4.dp, top = 12.dp))
            else ListCard(Modifier.padding(top = 4.dp)) {
                lines.forEachIndexed { i, line ->
                    if (i > 0) HorizontalDivider(color = Outline)
                    // Only Always items have an order to change, and they lead the list.
                    KitLineRow(k.name, line, if (i < k.always.size) i else null, k.always.lastIndex, onEdit, onMove)
                }
                pouches.forEachIndexed { i, p ->
                    if (i > 0 || lines.isNotEmpty()) HorizontalDivider(color = Outline)
                    KitRow(p.name, emoji = p.emoji, end = "${PackLists.count(p, lists)} ›") { onOpen(p.name) }
                }
            }
        }
        Text("＋ Add item", color = Primary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 14.dp).clip(CircleShape).border(1.dp, Primary, CircleShape)
                .clickable { onEdit(KitSlot(), null) }.padding(vertical = 14.dp))
    }
}

@Composable
private fun KitLineRow(kit: String, line: KitLine, at: Int?, last: Int, onEdit: (KitSlot, KitItem?) -> Unit, onMove: (Int, Int) -> Unit) {
    var drag by remember(kit, line.item.name) { mutableFloatStateOf(0f) }
    var height by remember { mutableIntStateOf(1) }
    var choosing by remember(kit, line.item.name) { mutableStateOf(false) }
    val move by rememberUpdatedState(onMove)
    Box {
        Row(
            Modifier.fillMaxWidth().zIndex(if (drag != 0f) 1f else 0f).offset { IntOffset(0, drag.roundToInt()) }.onSizeChanged { height = it.height.coerceAtLeast(1) }
                .background(if (drag != 0f) Surface2 else Surface1)
                .clickable { if (line.slots.size == 1) onEdit(line.slots.first(), line.item) else choosing = true }
                .let { m ->
                    if (at == null) m else m.pointerInput(kit, line.item.name, at, last) {
                        detectDragGesturesAfterLongPress(
                            onDrag = { change, amount -> change.consume(); drag += amount.y },
                            onDragCancel = { drag = 0f },
                            onDragEnd = {
                                val to = (at + (drag / height).roundToInt()).coerceIn(0, last)
                                drag = 0f
                                if (to != at) move(at, to)
                            }
                        )
                    }
                }.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            EmojiCell(line.item.emoji, Muted)
            Text(line.item.name, fontSize = 16.sp, modifier = Modifier.weight(1f))
            line.label?.let {
                Text(it, color = Amber, fontSize = 12.sp, textAlign = TextAlign.End,
                    // No weight here: a weighted label stops short of the right edge by however much it's narrower.
                    modifier = Modifier.widthIn(max = 170.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, AmberTint, RoundedCornerShape(12.dp)).padding(horizontal = 9.dp, vertical = 3.dp))
            }
        }
        // Taken and charged, say: pick which of the two to change.
        DropdownMenu(choosing, { choosing = false }, containerColor = Surface2) {
            line.slots.forEach { slot ->
                DropdownMenuItem(text = { Text("Change \"${Kits.label(slot) ?: "take it"}\"") }, onClick = { choosing = false; onEdit(slot, line.item) })
            }
        }
    }
}

/** What brings a kit along: every trip, or the triggers it has. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ComesSheet(k: Kit, onDismiss: () -> Unit, onRemove: (KitTrigger) -> Unit, onAdd: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Bg) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 24.dp)) {
            Text("When does ${k.name} come?", fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 12.dp))
            ListCard {
                val u = k.useWhen
                if (u == null) KitRow("Every trip", sub = "Add a trigger to bring it only on some days")
                else if (u.isEmpty()) KitRow("Only when you bring it", sub = "Or add a trigger below")
                u?.forEachIndexed { i, t ->
                    if (i > 0) HorizontalDivider(color = Outline)
                    KitRow(Kits.words(t.kind, t.arg), end = "×") { onRemove(t) }
                }
                HorizontalDivider(color = Outline)
                KitRow("＋ Add a trigger", add = true, onClick = onAdd)
            }
        }
    }
}

@Composable
private fun KitRow(text: String, emoji: String? = null, sub: String? = null, end: String? = null, add: Boolean = false, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (emoji != null) EmojiCell(emoji, Muted)
        Column(Modifier.weight(1f)) {
            Text(text, fontSize = 16.sp, color = if (add) Primary else TextMain, fontWeight = if (add) FontWeight.SemiBold else FontWeight.Normal)
            if (sub != null) Text(sub, color = Muted, fontSize = 13.sp)
        }
        if (end != null) Text(end, color = Muted, fontSize = 16.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choices(options: List<Pair<T, String>>, chosen: T, onPick: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
        options.forEach { (value, label) ->
            val on = value == chosen
            Text(label, fontSize = 13.sp, color = if (on) Primary else Muted, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(CircleShape).background(if (on) PrimaryTint else Surface1)
                    .border(1.dp, if (on) Primary else Outline, CircleShape).clickable { onPick(value) }
                    .padding(horizontal = 12.dp, vertical = 7.dp))
        }
    }
}

@Composable
private fun Label(text: String) = Text(text.uppercase(), color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp,
    modifier = Modifier.padding(top = 14.dp))

/** When an item comes: Always or a rule kind. The word or hours go in the box under it. */
private enum class When(val label: String, val kind: KitRule.Kind?) {
    ALWAYS("Always", null), LONG("Out long", KitRule.Kind.LONG), RAIN("Rain", KitRule.Kind.RAIN),
    COLD("Cold", KitRule.Kind.COLD), EVENT("Event says…", KitRule.Kind.EVENT)
}

private fun whenOf(kind: KitRule.Kind?) = When.entries.first { it.kind == kind }

/** Add or edit one item (kits-backpack-v1 sheet): emoji, name, when, what kind, and which kit. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ItemSheet(e: ItemEdit, kit: Kit, kits: List<Kit>, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: (KitItem, KitSlot, String) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var emoji by remember { mutableStateOf(e.item?.emoji?.takeIf { it != "•" } ?: "") }
    var name by remember { mutableStateOf(e.item?.name ?: "") }
    var whenAt by remember { mutableStateOf(whenOf(e.slot.kind)) }
    var arg by remember { mutableStateOf(e.slot.arg.ifEmpty { if (e.slot.kind == KitRule.Kind.LONG) "4" else "" }) }
    var group by remember { mutableStateOf(e.slot.group) }
    var toKit by remember { mutableStateOf(kit.name) }
    val needsArg = whenAt == When.EVENT || whenAt == When.LONG
    val cleanArg = when (whenAt) {
        When.EVENT -> arg.trim().lowercase()
        When.LONG -> arg.trim().toIntOrNull()?.coerceIn(1, 24)?.toString() ?: ""
        When.COLD -> arg.trim().toIntOrNull()?.toString() ?: ""
        else -> ""
    }
    val ok = name.isNotBlank() && (!needsArg || cleanArg.isNotEmpty())

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Surface1) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text(if (e.item == null) "Add to ${kit.name}" else "Edit ${e.item.name}", fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(emoji, { emoji = it.trim().take(8) }, singleLine = true, modifier = Modifier.width(72.dp),
                    shape = RoundedCornerShape(14.dp), colors = fieldColors(), placeholder = { Text("🙂") })
                OutlinedTextField(name, { name = it }, singleLine = true, modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp), colors = fieldColors(), placeholder = { Text("e.g. Power bank") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            }
            Label("When to take it")
            Choices(When.entries.map { it to it.label }, whenAt) { whenAt = it; if (it == When.LONG && arg.toIntOrNull() == null) arg = "4" else if (it == When.EVENT && arg.toIntOrNull() != null) arg = "" }
            if (whenAt == When.EVENT || whenAt == When.LONG || whenAt == When.COLD) OutlinedTextField(
                arg, { arg = it }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                shape = RoundedCornerShape(14.dp), colors = fieldColors(),
                label = { Text(when (whenAt) { When.EVENT -> "Word in the event title"; When.LONG -> "Hours out or more"; else -> "Low of (°C) or less, blank for 5" }) },
                keyboardOptions = if (whenAt == When.EVENT) KeyboardOptions.Default else KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            Label("What it's for")
            Choices(listOf(KitGroup.BAG to "Take it", KitGroup.CHARGE to "🔌 Charge the night before", KitGroup.WEAR to "Wear"), group) { group = it }
            if (kits.size > 1) {
                Label("Kit")
                Choices(kits.map { it.name to "${it.emoji} ${it.name}" }, toKit) { toKit = it }
            }
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (e.item != null) Text("Delete", color = Warn, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(CircleShape).border(1.dp, Outline, CircleShape).clickable(onClick = onDelete).padding(vertical = 13.dp))
                Text("Save", color = if (ok) OnPrimary else Muted, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(CircleShape).background(if (ok) Primary else Surface2).clickable(enabled = ok) {
                        val item = KitItem(emoji.ifBlank { "•" }, name.trim())
                        onSave(item, KitSlot(group, whenAt.kind, cleanArg), toKit)
                    }.padding(vertical = 13.dp))
            }
        }
    }
}

/** Adds a Use when line. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TriggerSheet(onDismiss: () -> Unit, onAdd: (KitTrigger) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var kind by remember { mutableStateOf(KitRule.Kind.EVENT) }
    var arg by remember { mutableStateOf("") }
    val clean = when (kind) {
        KitRule.Kind.EVENT -> arg.trim().lowercase()
        KitRule.Kind.LONG -> arg.trim().toIntOrNull()?.coerceIn(1, 24)?.toString() ?: ""
        KitRule.Kind.COLD -> arg.trim().toIntOrNull()?.toString() ?: ""
        KitRule.Kind.RAIN -> ""
    }
    val ok = (kind != KitRule.Kind.EVENT && kind != KitRule.Kind.LONG) || clean.isNotEmpty()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Surface1) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text("Bring this kit when…", fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Choices(listOf(KitRule.Kind.EVENT to "Event says…", KitRule.Kind.LONG to "Out long", KitRule.Kind.RAIN to "Rain", KitRule.Kind.COLD to "Cold"), kind) {
                kind = it; arg = if (it == KitRule.Kind.LONG) "4" else ""
            }
            if (kind != KitRule.Kind.RAIN) OutlinedTextField(
                arg, { arg = it }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                shape = RoundedCornerShape(14.dp), colors = fieldColors(),
                label = { Text(when (kind) { KitRule.Kind.EVENT -> "Word in the event title, e.g. work"; KitRule.Kind.LONG -> "Hours out or more"; else -> "Low of (°C) or less, blank for 5" }) },
                keyboardOptions = if (kind == KitRule.Kind.EVENT) KeyboardOptions.Default else KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            Text("Add", color = if (ok) OnPrimary else Muted, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp).clip(CircleShape).background(if (ok) Primary else Surface2)
                    .clickable(enabled = ok) { onAdd(KitTrigger(kind, clean)) }.padding(vertical = 13.dp))
        }
    }
}

/** Starts a new kit: a name and an emoji. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewKitSheet(taken: Set<String>, onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var emoji by remember { mutableStateOf("🏋️") }
    var name by remember { mutableStateOf("") }
    val ok = name.isNotBlank() && name.trim().lowercase() !in taken
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Surface1) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text("New kit", fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text("It comes when you bring it on Launch Pad, or once you add a trigger.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(emoji, { emoji = it.trim().take(8) }, singleLine = true, modifier = Modifier.width(72.dp),
                    shape = RoundedCornerShape(14.dp), colors = fieldColors())
                OutlinedTextField(name, { name = it }, singleLine = true, modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp), colors = fieldColors(), placeholder = { Text("e.g. Gym bag") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            }
            Text("Add kit", color = if (ok) OnPrimary else Muted, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp).clip(CircleShape).background(if (ok) Primary else Surface2)
                    .clickable(enabled = ok) { onAdd(name.trim(), emoji) }.padding(vertical = 13.dp))
        }
    }
}

private fun openKitInObsidian(ctx: android.content.Context, vault: Uri?, path: String) {
    val name = vault?.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/') ?: return
    val url = "obsidian://open?vault=${Uri.encode(name)}&file=${Uri.encode(path.removeSuffix(".md"))}"
    runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
