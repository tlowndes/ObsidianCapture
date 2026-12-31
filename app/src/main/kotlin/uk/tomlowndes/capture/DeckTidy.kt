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
import androidx.compose.ui.text.font.FontFamily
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
    // The Now hero card (polish-main-v4): a NOW label, the task big, and one Start button.
    if (item is NowItem.Line && !warn) {
        HeroCard(Modifier.padding(bottom = 12.dp).then(swipe)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("NOW", fontSize = TextCaption, fontFamily = FontFamily.Monospace, letterSpacing = 1.2.sp, color = Primary, modifier = Modifier.weight(1f))
                if (items.size > 1) Text(
                    "+${items.size - 1}", fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted,
                    modifier = Modifier.clip(CircleShape).background(Surface2).clickable(onClick = onNext).padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
            Text(item.text, fontSize = TitleSize, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            Box(Modifier.padding(top = 12.dp)) { MainButton(item.action) { item.onClick() } }
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).then(swipe).clip(RoundedCornerShape(14.dp))
            .background(if (warn) AmberTint else PrimaryTint)
            .then(if (item is NowItem.Line) Modifier.clickable(onClick = item.onClick) else Modifier)
            .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (item) {
            is NowItem.Line -> {
                Text(item.text, fontSize = TextBody, color = if (warn) Amber else TextMain, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.action, fontSize = TextSmall, color = if (warn) Amber else Primary, fontWeight = FontWeight.SemiBold)
            }
            is NowItem.Mood -> {
                Text("How was today?", fontSize = TextBody, modifier = Modifier.weight(1f))
                Mood.FACES.forEachIndexed { i, f ->
                    Text(f, fontSize = TextTitle, modifier = Modifier.clip(CircleShape).clickable { item.onPick(i + 1) }.padding(2.dp))
                }
            }
        }
        if (items.size > 1) Text(
            "+${items.size - 1}", fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted,
            modifier = Modifier.clip(CircleShape).background(Surface2).clickable(onClick = onNext).padding(horizontal = 8.dp, vertical = 2.dp)
        )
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

/** A small mono section label, with an optional link on the right. */
@Composable
internal fun SectionLabel(text: String, link: String? = null, onLink: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), fontSize = TextCaption, fontFamily = FontFamily.Monospace, letterSpacing = 1.2.sp, color = Muted, modifier = Modifier.weight(1f))
        if (link != null) Text(link, fontSize = TextCaption, color = Primary, modifier = if (onLink != null) Modifier.clickable(onClick = onLink) else Modifier)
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
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        if (lead != null) lead() else if (icon != null) Text(icon, fontSize = TextBody, modifier = Modifier.width(22.dp))
        Text(
            text, fontSize = TextBody, color = textColour, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            textDecoration = if (strike) TextDecoration.LineThrough else null
        )
        if (right != null) Text(right, fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = rightColour, maxLines = 1)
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
        "now", fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Primary,
        modifier = Modifier.border(1.dp, Color(0xFF2F3D63), RoundedCornerShape(99.dp)).padding(horizontal = 7.dp, vertical = 1.dp)
    )
}

/** A More tile, drawn like Hangar's grid tiles (same icon size, label, border and corner) so the two match. */
@Composable
internal fun RowScope.Tile(icon: String, title: String, sub: String?, dot: Boolean = false, colour: Color = TextMain, compact: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.weight(1f)) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface1).border(1.dp, Outline, RoundedCornerShape(14.dp))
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
