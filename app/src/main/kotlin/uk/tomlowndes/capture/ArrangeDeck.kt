package uk.tomlowndes.capture

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// ---- Arrange the Deck (deck-arrange-v1) ----

/** Saves the Deck's order. It outlives the page, so going straight back can't lose the last move. */
internal object DeckOrder {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val writing = Mutex()

    /**
     * Kept on the phone at once, then in the vault. Saves queue in the order they were made. [switched] when a tool or
     * section was switched on, so where everything shows is saved too; without it only the order and what's hidden are.
     */
    fun save(ctx: Context, uri: Uri, prefs: AppPrefs, s: PlaceState, switched: Boolean = false, onFail: suspend (Throwable) -> Unit) {
        val app = ctx.applicationContext
        val was = prefs.hangarTools to prefs.deckTiles
        DeckCache.saveLayout(app, s.layout)
        if (switched) { prefs.hangarTools = Hangar.format(s.hangar); prefs.deckTiles = Hangar.format(s.tiles) }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            writing.withLock {
                withContext(Dispatchers.IO) {
                    runCatching {
                        if (switched) PhonePlaces.save(app, uri, prefs, s)
                        DeckConfig.saveBlocks(appVault(app, uri), s.layout)
                    }
                }
            }.onFailure {
                if (switched) { prefs.hangarTools = was.first; prefs.deckTiles = was.second }
                onFail(it)
            }
        }
    }

    /** Runs [read] once any save has landed, so the Deck never reads the order from before it. */
    suspend fun <T> settled(read: suspend () -> T): T = writing.withLock { read() }
}

private val DeckBlock.icon: String
    get() = when (this) {
        DeckBlock.WEATHER -> "🌦"
        DeckBlock.RAIL -> HangarTool.TICKET_RAIL.icon
        DeckBlock.BRIEF -> "☀"
        DeckBlock.NOW -> "☆"
        DeckBlock.WORKLOG -> "⏱"
        DeckBlock.UP_NEXT -> "📅"
        DeckBlock.TOOLS -> "▦"
        DeckBlock.ALSO -> "⋯"
        DeckBlock.SPEND -> "£"
        DeckBlock.MORE -> "📖"
    }

/** What's in a section, where its name doesn't say. */
private val DeckBlock.inside: String?
    get() = when (this) {
        DeckBlock.NOW -> "Your task, then what follows"
        DeckBlock.ALSO -> "Chores that need doing"
        else -> null
    }

/** Holding a section on the Deck opens Arrange the Deck. Taps and scrolling still reach what's inside it. */
@Composable
internal fun Modifier.holdToArrange(onHold: () -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    val hold by rememberUpdatedState(onHold)
    return pointerInput(Unit) {
        detectDragGesturesAfterLongPress(onDragStart = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            hold()
        }) { change, _ -> change.consume() }
    }
}

/** The Deck's gap under a section, or nothing when the section is empty. */
internal fun Modifier.gapBelow() = layout { m, c ->
    val p = m.measure(c)
    layout(p.width, if (p.height == 0) 0 else p.height + 10.dp.roundToPx()) { p.place(0, 0) }
}

/**
 * One row per section that's on. Drag a grip, or hold a row, to move it; ✕ hides it (deck-flow-v4). Hidden ones are
 * listed underneath to bring back. Every change is saved as it's made.
 */
@Composable
fun ArrangeDeckScreen(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, onShowOrHide: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var places by remember { mutableStateOf<PlaceState?>(null) }
    var adding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val secrets = remember { SecretStore(ctx) }
    var worklogReady by remember { mutableStateOf(secrets.worklogClient() != null) }
    var worklogSetup by remember { mutableStateOf(false) }
    LaunchedEffect(vault) {
        val uri = vault ?: return@LaunchedEffect
        places = DeckOrder.settled {
            withContext(Dispatchers.IO) { runCatching { PhonePlaces.load(ctx, uri, prefs) }.getOrElse { PlaceState(DeckLayout(), Hangar.parse(prefs.hangarTools).orEmpty(), deckTiles(prefs)) } }
        }
    }
    fun save(s: PlaceState, switched: Boolean = false) {
        val uri = vault ?: return
        places = s
        DeckOrder.save(ctx, uri, prefs, s, switched) { snack.showSnackbar("Couldn't save: ${it.message}") }
    }
    /** Saves [s] and offers to put the Deck back how it was. */
    fun saveUndoable(s: PlaceState, says: String) {
        val was = places?.layout ?: return
        save(s)
        scope.launch {
            snack.currentSnackbarData?.dismiss()
            if (snack.showSnackbar(says, "Undo", duration = SnackbarDuration.Short) != SnackbarResult.ActionPerformed) return@launch
            // Only what ✕ changes goes back, so a switch made since stays.
            places?.let { now -> save(now.copy(layout = now.layout.copy(blocks = was.blocks, toolCards = was.toolCards, hiddenBlocks = was.hiddenBlocks))) }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        PageHead("Arrange the Deck", onBack, sub = "Drag to move. ✕ to hide.") { HeadAction("Done", onClick = onBack) }
        if (vault == null) { NoVault(); return@Column }
        val p = places
        if (p == null) { LoadingLine(); return@Column }
        val l = p.layout
        val order = DeckItem.inOrder(l)
        val cards = p.cardTools()
        /** Worklog has nothing to show until it's set up, so it waits with the hidden ones. */
        fun on(b: DeckBlock) = b.shown(l) && (b != DeckBlock.WORKLOG || worklogReady)
        val shown = order.filter { r -> r.block?.let { on(it) } ?: (r.tool in cards) }
        val hidden = order.mapNotNull { it.block }.filter { !on(it) }
        fun saveOrder(blocks: List<DeckItem>) = save(p.copy(layout = l.copy(blocks = blocks)))
        fun remove(r: DeckItem) {
            r.block?.let { saveUndoable(p.withoutBlock(it), "${it.label} hidden") }
            r.tool?.let { saveUndoable(p.withoutCard(it), "${it.title} is a small tile again") }
        }
        fun show(b: DeckBlock) = save(p.withBlock(b), switched = true)

        var held by remember { mutableStateOf<DeckItem?>(null) }
        var by by remember { mutableFloatStateOf(0f) }
        var rowPx by remember { mutableIntStateOf(0) }
        val gapPx = with(LocalDensity.current) { GAP.roundToPx() }
        val step = (rowPx + gapPx).coerceAtLeast(1)
        val from = shown.indexOf(held)
        val to = if (from < 0) -1 else (from + (by / step).roundToInt()).coerceIn(0, shown.lastIndex)

        fun move(a: Int, b: Int) { if (a != b) saveOrder(DeckItem.moved(order, shown, a, b)) }
        // The drag gesture outlives a redraw, so it always asks for the newest of these.
        val drop by rememberUpdatedState { if (from >= 0) move(from, to); held = null; by = 0f }

        Box(Modifier.fillMaxWidth()) {
            if (from >= 0) Slot(Modifier.offset { IntOffset(0, to * step) }.height(with(LocalDensity.current) { rowPx.toDp() }))
            Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
                shown.forEachIndexed { i, b ->
                    key(b.id) {
                        val lifted = b == held
                        // The rows between where it was and where it would land step aside.
                        val shift = when {
                            from < 0 || lifted -> 0
                            i in (from + 1)..to -> -step
                            i in to until from -> step
                            else -> 0
                        }
                        fun lift() { haptics.performHapticFeedback(HapticFeedbackType.LongPress); held = b; by = 0f }
                        ArrangeRow(
                            b, lifted,
                            Modifier.zIndex(if (lifted) 1f else 0f).onSizeChanged { rowPx = it.height }
                                .offset { IntOffset(0, if (lifted) by.roundToInt() else shift) }
                                .pointerInput(b) {
                                    detectDragGesturesAfterLongPress(onDragStart = { lift() }, onDragEnd = { drop() }, onDragCancel = { held = null; by = 0f }) { c, d ->
                                        c.consume(); by += d.y
                                    }
                                }
                                .semantics(mergeDescendants = true) {
                                    customActions = listOfNotNull(
                                        if (i > 0) CustomAccessibilityAction("Move up") { move(i, i - 1); true } else null,
                                        if (i < shown.lastIndex) CustomAccessibilityAction("Move down") { move(i, i + 1); true } else null,
                                        CustomAccessibilityAction(if (b.tool != null) "Make it a small tile" else "Hide it") { remove(b); true },
                                    )
                                },
                            grip = Modifier.pointerInput(b) {
                                detectDragGestures(onDragStart = { lift() }, onDragEnd = { drop() }, onDragCancel = { held = null; by = 0f }) { c, d ->
                                    c.consume(); by += d.y
                                }
                            },
                            onRemove = { remove(b) }
                        )
                    }
                }
            }
        }
        AddLink("＋ Add a tool as a card", Modifier.padding(top = 6.dp)) { adding = true }
        if (hidden.isNotEmpty()) {
            SectionLabel("Hidden")
            Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
                hidden.forEach { b ->
                    if (b == DeckBlock.WORKLOG && !worklogReady) HiddenRow(b, "Set up ›") { worklogSetup = true }
                    else HiddenRow(b, "＋ Show") { show(b) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            AddLink("Use the usual order") { saveOrder(emptyList()) }
            AddLink("What's on screen ›", onClick = onShowOrHide)
        }
        PageNote("Hiding a section only takes it off the Deck. Nothing in it is changed or deleted. ✕ on a tool turns it back into a small tile. Reminders to leave and other alerts stay near the top.")
    }
    if (worklogSetup) WorklogSetupDialog(onDismiss = { worklogSetup = false }, onChanged = {
        worklogReady = secrets.worklogClient() != null
        if (worklogReady) places?.let { save(it.withBlock(DeckBlock.WORKLOG), switched = true) }
    })
    val now = places
    if (adding && now != null) DeckSheet({ adding = false }, full = true) { AddToolCard(now.cardTools()) { save(now.withCard(it), switched = true) } }
}

private val GAP = 8.dp

/** Every tool that can be a card, with what its card shows. It stays open, so you can add a few. */
@Composable
private fun AddToolCard(added: List<HangarTool>, onAdd: (HangarTool) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text("Add a tool as a card", fontSize = TextTitle, fontWeight = FontWeight.Bold)
        Text("It leaves the Tools tiles and gets its own card.", fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
        CARD_TOOLS.forEachIndexed { i, t ->
            val on = t in added
            LineRow(
                t.title, t.cardLine, divider = i < CARD_TOOLS.lastIndex, onClick = if (on) null else ({ onAdd(t) }),
                lead = {
                    Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                        Text(t.icon, fontSize = TextTitle, color = t.colour(), maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics { })
                    }
                },
                trailing = { Text(if (on) "✓ Added" else "＋ Add", fontSize = TextLink, color = if (on) Muted else Primary, fontWeight = FontWeight.SemiBold) }
            )
        }
    }
}

@Composable
private fun ArrangeRow(b: DeckItem, lifted: Boolean, modifier: Modifier, grip: Modifier, onRemove: () -> Unit) {
    Row(
        modifier.fillMaxWidth().then(if (lifted) Modifier.rotate(-1f).shadow(16.dp, CardShape) else Modifier)
            .clip(CardShape).background(if (lifted) NextBg else Surface1)
            .border(if (lifted) 2.dp else 1.dp, if (lifted) Primary else Outline, CardShape).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RowIcon(b.block?.icon ?: b.tool!!.icon, b.tool?.colour() ?: Primary)
        Column(Modifier.weight(1f)) {
            Text(b.label, fontSize = TextBody, maxLines = 1, overflow = TextOverflow.Ellipsis)
            b.block?.inside?.let { Text(it, fontSize = TextSmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Box(
            Modifier.width(48.dp).heightIn(min = 54.dp).clickable(onClick = onRemove).semantics { contentDescription = if (b.tool != null) "Make ${b.label} a small tile" else "Hide ${b.label}" }, contentAlignment = Alignment.Center
        ) { Text("✕", fontSize = TextBody, color = Muted, modifier = Modifier.clearAndSetSemantics { }) }
        Box(grip.heightIn(min = 54.dp).width(56.dp), contentAlignment = Alignment.Center) {
            Text("⠿", fontSize = TextTitle, color = if (lifted) Primary else Muted, modifier = Modifier.clearAndSetSemantics { })
        }
    }
}

@Composable
private fun RowIcon(icon: String, colour: Color) = Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
    Text(icon, fontSize = TextTitle, color = colour, maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics { })
}

/** A section that's off the Deck, dashed and quiet, with how to bring it back. */
@Composable
private fun HiddenRow(b: DeckBlock, action: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(CardShape).drawBehind {
        drawRoundRect(Outline, cornerRadius = CornerRadius(16.dp.toPx()), style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
    }.clickable(onClickLabel = "Show ${b.label}", onClick = onClick).heightIn(min = 50.dp).padding(horizontal = 16.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
) {
    RowIcon(b.icon, Muted)
    Text(b.label, fontSize = TextBody, color = Muted, maxLines = 1, modifier = Modifier.weight(1f))
    Text(action, fontSize = TextLink, color = Primary, fontWeight = FontWeight.SemiBold)
}

/** The dashed space where the held row will land. */
@Composable
private fun Slot(modifier: Modifier) {
    Box(modifier.fillMaxWidth().drawBehind {
        drawRoundRect(Primary, cornerRadius = CornerRadius(16.dp.toPx()),
            style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
    })
}
