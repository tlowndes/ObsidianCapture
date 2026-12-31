package uk.tomlowndes.capture

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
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
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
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

    /** Kept on the phone at once, then in the vault. Saves queue in the order they were made. */
    fun save(ctx: Context, uri: Uri, blocks: List<DeckBlock>, onFail: suspend (Throwable) -> Unit) {
        val app = ctx.applicationContext
        DeckCache.saveBlocks(app, blocks)
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            writing.withLock { withContext(Dispatchers.IO) { runCatching { DeckConfig.saveBlocks(appVault(app, uri), blocks) } } }.onFailure { onFail(it) }
        }
    }

    /** Runs [read] once any save has landed, so the Deck never reads the order from before it. */
    suspend fun <T> settled(read: suspend () -> T): T = writing.withLock { read() }
}

private val DeckBlock.icon: String
    get() = when (this) {
        DeckBlock.RAIL -> HangarTool.TICKET_RAIL.icon
        DeckBlock.BRIEF -> "☀"
        DeckBlock.NOW -> "☆"
        DeckBlock.THEN -> "✓"
        DeckBlock.WORKLOG -> "⏱"
        DeckBlock.UP_NEXT -> "📅"
        DeckBlock.TOOLS -> "▦"
        DeckBlock.ALSO -> "⋯"
        DeckBlock.SPEND -> "£"
        DeckBlock.MORE -> "🔁"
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

/** One row per section that's on. Drag a grip, or hold a row, to move it; each drop is saved. */
@Composable
fun ArrangeDeckScreen(vault: Uri?, snack: SnackbarHostState, onShowOrHide: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var layout by remember { mutableStateOf<DeckLayout?>(null) }
    LaunchedEffect(vault) {
        val uri = vault ?: return@LaunchedEffect
        layout = DeckOrder.settled { withContext(Dispatchers.IO) { runCatching { DeckConfig.load(appVault(ctx, uri)) }.getOrDefault(DeckLayout()) } }
    }
    fun save(blocks: List<DeckBlock>) {
        val uri = vault ?: return
        layout = layout?.copy(blocks = blocks)
        DeckOrder.save(ctx, uri, blocks) { snack.showSnackbar("Couldn't save: ${it.message}") }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        PageHead("Arrange the Deck", onBack, sub = "Drag a row up or down.") { HeadAction("Done", onClick = onBack) }
        if (vault == null) { NoVault(); return@Column }
        val l = layout
        if (l == null) { LoadingLine(); return@Column }
        val order = DeckBlock.inOrder(l)
        val shown = order.filter { it.shown(l.hidden) }

        var held by remember { mutableStateOf<DeckBlock?>(null) }
        var by by remember { mutableFloatStateOf(0f) }
        var rowPx by remember { mutableIntStateOf(0) }
        val gapPx = with(LocalDensity.current) { GAP.roundToPx() }
        val step = (rowPx + gapPx).coerceAtLeast(1)
        val from = shown.indexOf(held)
        val to = if (from < 0) -1 else (from + (by / step).roundToInt()).coerceIn(0, shown.lastIndex)

        fun move(a: Int, b: Int) { if (a != b) save(DeckBlock.moved(order, shown, a, b)) }
        // The drag gesture outlives a redraw, so it always asks for the newest of these.
        val drop by rememberUpdatedState { if (from >= 0) move(from, to); held = null; by = 0f }

        Box(Modifier.fillMaxWidth()) {
            if (from >= 0) Slot(Modifier.offset { IntOffset(0, to * step) }.height(with(LocalDensity.current) { rowPx.toDp() }))
            Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
                shown.forEachIndexed { i, b ->
                    key(b) {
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
                                    )
                                },
                            grip = Modifier.pointerInput(b) {
                                detectDragGestures(onDragStart = { lift() }, onDragEnd = { drop() }, onDragCancel = { held = null; by = 0f }) { c, d ->
                                    c.consume(); by += d.y
                                }
                            }
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            AddLink("Back to usual order") { save(emptyList()) }
            AddLink("Show or hide ›", onClick = onShowOrHide)
        }
        PageNote("Reminders to leave and other alerts stay near the top.")
    }
}

private val GAP = 8.dp

@Composable
private fun ArrangeRow(b: DeckBlock, lifted: Boolean, modifier: Modifier, grip: Modifier) {
    Row(
        modifier.fillMaxWidth().then(if (lifted) Modifier.rotate(-1f).shadow(16.dp, CardShape) else Modifier)
            .clip(CardShape).background(if (lifted) NextBg else Surface1)
            .border(if (lifted) 2.dp else 1.dp, if (lifted) Primary else Outline, CardShape).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
            Text(b.icon, fontSize = TextTitle, color = Primary, maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics { })
        }
        Text(b.label, fontSize = TextBody, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Box(grip.heightIn(min = 54.dp).width(56.dp), contentAlignment = Alignment.Center) {
            Text("⠿", fontSize = TextTitle, color = if (lifted) Primary else Muted, modifier = Modifier.clearAndSetSemantics { })
        }
    }
}

/** The dashed space where the held row will land. */
@Composable
private fun Slot(modifier: Modifier) {
    Box(modifier.fillMaxWidth().drawBehind {
        drawRoundRect(Primary, cornerRadius = CornerRadius(16.dp.toPx()),
            style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
    })
}
