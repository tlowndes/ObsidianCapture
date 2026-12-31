package uk.tomlowndes.capture

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// Shared pieces of Launch Pad, Night Pad and their kits (launch-pad-declutter-v1).

internal val PadInk = Color(0xFF0D1630)
internal val PadSoft = Color(0xFF4D5875)
internal val PadLine = Color(0xFFCFD5E3)
internal val PadAmber = Color(0xFF8A5200)
internal val PadGreen = Color(0xFF1D7A4C)
internal val PadSkipFill = Color(0xFFF4F6FB)

/** One line in a pad's ⋯ menu. */
internal data class PadAction(val label: String, val onClick: () -> Unit)

/** Back, the page's name (tap it to switch kit when [onSwitch] is set) and ⋯ for everything you rarely need. */
@Composable
internal fun PadHeader(title: String, onBack: () -> Unit, onSwitch: (() -> Unit)? = null, menu: List<PadAction> = emptyList()) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Muted) }
        Box(Modifier.weight(1f)) {
            Row(
                Modifier.clip(RoundedCornerShape(10.dp))
                    .let { if (onSwitch != null) it.clickable(onClickLabel = "Switch kit", onClick = onSwitch) else it }
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(title, fontSize = TextTitle, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (onSwitch != null) Text("▾", color = Primary, fontSize = TextTitle, fontWeight = FontWeight.Bold)
            }
        }
        if (menu.isNotEmpty()) Box {
            IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, "More", tint = Muted) }
            DropdownMenu(open, { open = false }, containerColor = Surface2) {
                menu.forEach { a -> DropdownMenuItem(text = { Text(a.label, fontSize = TextBody) }, onClick = { open = false; a.onClick() }) }
            }
        }
    }
}

/** One place to go in the switcher: the pad itself (null [key]) or a kit. */
internal data class PadPlace(val key: String?, val title: String, val state: String, val nudge: Boolean = false)

/** Every kit with what it needs, from a tap on the page's name. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PadSwitcher(heading: String, places: List<PadPlace>, current: String?, onDismiss: () -> Unit, onNew: () -> Unit, onPick: (String?) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Bg) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = 24.dp)) {
            Text(heading, fontSize = TextTitle, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 12.dp))
            ListCard {
                places.forEachIndexed { i, p ->
                    if (i > 0) HorizontalDivider(color = Outline)
                    Row(Modifier.fillMaxWidth().background(if (p.key == current) PrimaryTint else Surface1).clickable { onPick(p.key) }
                        .padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.title, fontSize = TextBody, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(p.state, color = if (p.nudge) Amber else Muted, fontSize = TextSmall, maxLines = 1, modifier = Modifier.padding(start = 10.dp))
                    }
                }
            }
            Text("＋ New kit", color = Primary, fontSize = TextBody, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onNew).padding(horizontal = 14.dp, vertical = 12.dp))
        }
    }
}

/** The light card the lists sit on. */
@Composable
internal fun PadCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(TextMain).padding(horizontal = 16.dp, vertical = 6.dp), content = content)

/** A small heading inside a [PadCard]. */
@Composable
internal fun PadHeading(text: String) =
    Text(text, color = PadSoft, fontSize = TextSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))

/** An empty ring while it's to do, a green tick once it's done. */
@Composable
internal fun PadTick(done: Boolean) {
    // The same box either way, so ticks and rings share one column.
    Box(Modifier.size(22.dp).let { if (done) it else it.border(2.dp, Color(0xFF7D88A5), CircleShape) }, contentAlignment = Alignment.Center) {
        if (done) Text("✓", color = PadGreen, fontSize = TextTitle, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
    }
}

/** Quiet Skip pill. Same slot on every checklist row so ticks stay in one column. */
internal val SkipSlotWidth = 58.dp

@Composable
internal fun SkipChip(onClick: () -> Unit, ink: Color = PadSoft, line: Color = PadLine, fill: Color = PadSkipFill) {
    Text(
        "Skip", color = ink, fontSize = TextCaption, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(fill).border(1.dp, line, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

@Composable
internal fun SkipSlot(show: Boolean, onSkip: (() -> Unit)?, ink: Color = PadSoft, line: Color = PadLine, fill: Color = PadSkipFill) {
    Box(Modifier.width(SkipSlotWidth), contentAlignment = Alignment.CenterEnd) {
        if (show && onSkip != null) SkipChip(onSkip, ink, line, fill)
    }
}

/** A row's emoji in a column of its own, so every name starts at the same place. No emoji shows a small dot. */
@Composable
internal fun EmojiCell(emoji: String, dot: Color) {
    val width = with(LocalDensity.current) { 24.sp.toDp() }
    Box(Modifier.width(width), contentAlignment = Alignment.Center) {
        Text(emoji.ifBlank { "•" }, color = dot, fontSize = TextBody, maxLines = 1, softWrap = false)
    }
}

/** "2 grabbed": what's done, folded away. Tap to see it and undo any of it. */
@Composable
internal fun FoldRow(text: String, open: Boolean, ink: Color = PadSoft, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Hide" else "Show", onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("✓", color = if (ink == PadSoft) PadGreen else Green, fontSize = TextBody, fontWeight = FontWeight.Bold)
        Text(text, color = ink, fontSize = TextBody, modifier = Modifier.weight(1f))
        Text(if (open) "⌄" else "›", color = ink, fontSize = TextBody)
    }

/** The last tick or skip, for a few seconds. It sits above the big button, where a snackbar would cover it. */
internal class UndoSlot {
    var last by mutableStateOf<Pair<String, () -> Unit>?>(null)
        private set
    fun show(text: String, revert: () -> Unit) { last = text to revert }
    fun clear() { last = null }
}

@Composable
internal fun UndoLine(slot: UndoSlot) {
    val now = slot.last ?: return
    LaunchedEffect(now) { delay(10_000); slot.clear() }
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(now.first, color = Muted, fontSize = TextBody, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp))
        Text("Undo", color = Primary, fontSize = TextBody, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(CircleShape).clickable { slot.clear(); now.second() }.padding(horizontal = 12.dp, vertical = 8.dp))
    }
}
