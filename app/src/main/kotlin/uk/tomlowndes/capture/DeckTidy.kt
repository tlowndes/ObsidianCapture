package uk.tomlowndes.capture

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

// Tidy-up (mockups/tidy-v1): one hero per screen, the rest as quiet rows.

/** One thing waiting at the top of the Deck: shut down, mood or a missing vault. */
internal sealed class NowItem {
    /** [onDismiss]: swiping the line sideways sets it aside (the evening check-in, for tonight). */
    data class Line(val text: String, val action: String, val warn: Boolean = false, val onDismiss: (() -> Unit)? = null, val onClick: () -> Unit) : NowItem()
    data class Mood(val onPick: (Int) -> Unit) : NowItem()
}

/** The slim "Now" line: the first waiting item, with "+N" to step through the rest. */
@Composable
internal fun NowLine(items: List<NowItem>, index: Int, onNext: () -> Unit) {
    if (items.isEmpty()) return
    val item = items[index % items.size]
    val warn = item is NowItem.Line && item.warn
    val dismiss = (item as? NowItem.Line)?.onDismiss
    var dragX by remember(item) { mutableFloatStateOf(0f) }
    val swipe = if (dismiss == null) Modifier else Modifier
        .offset { IntOffset(dragX.roundToInt(), 0) }
        .graphicsLayer { alpha = (1f - kotlin.math.abs(dragX) / 600f).coerceIn(0.2f, 1f) }
        .pointerInput(item) {
            detectHorizontalDragGestures(
                onDragEnd = { if (kotlin.math.abs(dragX) > 120.dp.toPx()) dismiss() else dragX = 0f },
                onDragCancel = { dragX = 0f },
            ) { _, delta -> dragX += delta }
        }
    val more: (@Composable () -> Unit)? = if (items.size > 1) ({
        Text(
            "+${items.size - 1}", fontSize = TextSmall, fontWeight = FontWeight.SemiBold, color = Muted,
            modifier = Modifier.clip(CircleShape).background(Surface2).clickable(onClick = onNext).padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }) else null
    // A slim reminder in the shared row, so NowHero stays the only big card on the Deck.
    when (item) {
        is NowItem.Line -> {
            // "🌙 Shut down · 3 left, then check in": what it is on the first line, the detail under it.
            val (head, detail) = item.text.split(" · ", limit = 2).let { it[0] to it.getOrNull(1) }
            RowSurface(
                head, detail?.replaceFirstChar { it.uppercase() }, link = item.action, modifier = Modifier.padding(bottom = 10.dp).then(swipe),
                linkColour = if (warn) Amber else Primary, titleColour = if (warn) Amber else TextMain, onClick = item.onClick, trailing = more
            )
        }
        is NowItem.Mood -> RowSurface("How was today?", modifier = Modifier.padding(bottom = 10.dp), trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mood.FACES.forEachIndexed { i, f ->
                    Text(f, fontSize = TextTitle, modifier = Modifier.clip(CircleShape).clickable { item.onPick(i + 1) }.padding(4.dp))
                }
                more?.invoke()
            }
        })
    }
}

/** Date and weather on the left (tap for the day's strip), the energy switch on the right. */
@Composable
internal fun SubLine(text: String, onClick: (() -> Unit)? = null, right: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = Muted, fontSize = TextSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 4.dp).padding(end = 8.dp))
        right()
    }
}

/** A section heading, with an optional link on the right. */
@Composable
internal fun SectionLabel(text: String, link: String? = null, onLink: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { GroupLabel(text) }
        if (link != null) Text(link, fontSize = TextLink, fontWeight = FontWeight.SemiBold, color = Primary, modifier = if (onLink != null) Modifier.clickable(onClick = onLink) else Modifier)
    }
}

/** One row inside a grouped card: icon, text, a quiet right-hand value. */
@Composable
internal fun QuietRow(
    icon: String?, text: String, right: String? = null, rightColour: Color = Muted, textColour: Color = TextMain,
    highlight: Boolean = false, onClick: (() -> Unit)? = null, lead: (@Composable () -> Unit)? = null,
    strike: Boolean = false, trailing: (@Composable () -> Unit)? = null
) {
    Row(
        Modifier.fillMaxWidth().background(if (highlight) PrimaryTint else Color.Transparent)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (lead != null) lead() else if (icon != null) Text(icon, fontSize = TextBody, modifier = Modifier.width(22.dp))
        Text(
            text, fontSize = TextBody, color = textColour, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            textDecoration = if (strike) TextDecoration.LineThrough else null
        )
        if (right != null) Text(right, fontSize = TextLink, color = rightColour, maxLines = 1)
        trailing?.invoke()
    }
}

/** A card of [rows], with dividers between them. */
@Composable
internal fun RowsCard(rows: List<@Composable () -> Unit>) {
    if (rows.isEmpty()) return
    DeckCard {
        rows.forEachIndexed { i, r ->
            if (i > 0) HorizontalDivider(color = Outline)
            r()
        }
    }
}

/**
 * Today's rows from the calendar: current event highlighted, finished ones faded and, from two up, folded into
 * "✓ N earlier" (past-events-highlights-v1); Connect or Reconnect when needed.
 */
internal fun calendarRows(
    sources: List<CalendarSource>?, cache: List<CalendarCache>, onConnect: () -> Unit,
    earlierOpen: Boolean = false, withEvents: Boolean = true, onToggleEarlier: () -> Unit = {}
): List<@Composable () -> Unit> {
    if (sources == null) return emptyList()
    val hasApp = cache.any { it.id == AppEvents.CAL_ID && it.events.any { e -> e.on(LocalDate.now()) } }
    if (sources.isEmpty() && !hasApp) return listOf<@Composable () -> Unit>({ QuietRow("📅", "Calendar", "Connect ›", Primary, onClick = onConnect) })
    val on = sources.filter { it.enabled }.map { it.id }.toSet()
    val mine = cache.filter { it.id in on || it.id == AppEvents.CAL_ID }
    val today = LocalDate.now()
    val now = LocalDateTime.now()
    val hm = DateTimeFormatter.ofPattern("HH:mm")
    val events = mine.flatMap { it.events }.filter { it.on(today) }
    val out = mutableListOf<@Composable () -> Unit>()
    if (mine.any { !it.ok }) out.add { QuietRow("📅", "Calendar out of date", "Reconnect ›", Amber, onClick = onConnect) }
    if (withEvents) TodayEvents.rows(events, now, earlierOpen).forEach { r ->
        when (r) {
            is TodayRow.Earlier -> out.add {
                QuietRow(
                    null, TodayEvents.earlierLabel(r), if (r.open) "▴" else "show ▾", textColour = Muted, onClick = onToggleEarlier
                )
            }
            is TodayRow.Event -> {
                val e = r.event
                val live = e.isNow(now)
                out.add {
                    // Events added in the app (tower-bar-events-v1): teal ○, with the place.
                    val mineApp = e.calendarId == AppEvents.CAL_ID
                    QuietRow(
                        if (mineApp) "○" else "📅", e.title + (if (mineApp) e.location?.let { " · 📍 $it" } ?: "" else ""), if (e.allDay) "all day" else e.start.toLocalTime().format(hm), highlight = live,
                        rightColour = if (r.past) PastFaint else if (live) Primary else Muted,
                        textColour = if (r.past) PastFaint else TextMain,
                        trailing = if (live) ({ NowBadge() }) else null
                    )
                }
            }
        }
    }
    return out
}

private val PastFaint = Faint

@Composable
private fun NowBadge() {
    Text(
        "now", fontSize = TextCaption, color = Primary,
        modifier = Modifier.border(1.dp, PinnedEdge, PillShape).padding(horizontal = 7.dp, vertical = 1.dp)
    )
}

/** A More tile, drawn like Hangar's grid tiles (same icon size, label, border and corner) so the two match. */
@Composable
internal fun RowScope.Tile(icon: String, title: String, sub: String?, dot: Boolean = false, colour: Color = TextMain, compact: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.weight(1f)) {
        Column(
            Modifier.fillMaxWidth().clip(CardShape).background(Surface1).border(1.dp, Outline, CardShape)
                .clickable(onClick = onClick).padding(horizontal = if (compact) 2.dp else 6.dp, vertical = if (compact) 7.dp else 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (compact) {
                // The Deck's More tiles (deck-ticket-rail-hero-v1): a fixed icon box so every name lines up, one line
                // of name, and the small line only when something needs you.
                Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) {
                    Text(icon, fontSize = TextTitle, modifier = Modifier.clearAndSetSemantics { })
                }
                Text(title, color = colour, fontWeight = FontWeight.SemiBold, fontSize = TextCaption, maxLines = 1, softWrap = false,
                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                if (dot && sub != null) Text(sub, color = Muted, fontSize = TextCaption, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            } else {
                Text(icon, fontSize = TextTitle, modifier = Modifier.clearAndSetSemantics { })
                Text(title, color = colour, fontWeight = FontWeight.SemiBold, fontSize = TextSmall, maxLines = 2,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
                Text(sub ?: " ", color = Muted, fontSize = TextCaption, maxLines = 1, textAlign = TextAlign.Center)
            }
        }
        if (dot) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(8.dp).clip(CircleShape).background(Green))
    }
}

/** Up to four tiles side by side, as Hangar's grid; empty slots keep the others the same width. */
@Composable
internal fun TileRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}
