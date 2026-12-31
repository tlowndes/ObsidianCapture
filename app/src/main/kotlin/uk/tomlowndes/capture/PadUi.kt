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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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

/** One line in a pad's ⋯ menu. */
internal data class PadAction(val label: String, val onClick: () -> Unit)

/** The page header for a pad or a kit: tap the name to switch kit, with Print beside ⋯ for everything you rarely need. */
@Composable
internal fun PadHeader(
    title: String, onBack: () -> Unit, onSwitch: (() -> Unit)? = null, menu: List<PadAction> = emptyList(),
    sub: String? = null, subColour: Color = Muted, back: String = LocalBackTo.current,
) {
    var open by remember { mutableStateOf(false) }
    val print = menu.firstOrNull { it.label.endsWith("Print") }
    val rest = menu.filter { it != print }
    PageHead(title, onBack, sub, back, subColour, onSwitch) {
        if (print != null) HeadAction("🖨 Print", Muted, print.onClick)
        if (rest.isNotEmpty()) Box {
            IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, "More", tint = Muted) }
            DropdownMenu(open, { open = false }, containerColor = Surface2) {
                rest.forEach { a -> DropdownMenuItem(text = { Text(a.label, fontSize = TextBody) }, onClick = { open = false; a.onClick() }) }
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
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Surface1) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = 24.dp)) {
            Text(heading, fontSize = TextTitle, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
            places.forEach { p ->
                LineRow(p.title, titleColour = if (p.key == current) Primary else TextMain, onClick = { onPick(p.key) },
                    trailing = { Text(p.state, color = if (p.nudge) Amber else Muted, fontSize = TextSmall, maxLines = 1) })
            }
            AddLink("＋ New kit", onClick = onNew)
        }
    }
}

/** The card a list's sections sit on. */
@Composable
internal fun PadCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(CardShape).background(Surface1).border(1.dp, Outline, CardShape).padding(horizontal = 16.dp, vertical = 6.dp), content = content)

/** A small heading inside a [PadCard]. */
@Composable
internal fun PadHeading(text: String) = Box(Modifier.padding(top = 10.dp, bottom = 2.dp)) { GroupLabel(text) }

/** The quiet Skip on a row. */
@Composable
internal fun SkipLink(onClick: () -> Unit) =
    Text("Skip", color = Muted, fontSize = TextSmall, modifier = Modifier.clip(PillShape).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp))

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
internal fun FoldRow(text: String, open: Boolean, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Hide" else "Show", onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("✓", color = Green, fontSize = TextBody, fontWeight = FontWeight.Bold)
        Text(text, color = Muted, fontSize = TextBody, modifier = Modifier.weight(1f))
        Text(if (open) "▾" else "›", color = Muted, fontSize = TextBody)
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
