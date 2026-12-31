package uk.tomlowndes.capture

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// The shared pieces of every page that opens over a tab (look A): its header, plain rows, and empty states.

/** The name of the screen back goes to, for "‹ Deck". Set from the trail in MainActivity. */
internal val LocalBackTo = compositionLocalOf { "Back" }

/** The one page header: "‹ Deck" with quiet actions on its line, then the title and a line under it. */
@Composable
internal fun PageHead(
    title: String?, onBack: () -> Unit, sub: String? = null, back: String = LocalBackTo.current,
    subColour: Color = Muted, onTitle: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Text("‹ $back", color = Primary, fontSize = TextBody, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clip(SmallShape).clickable(onClick = onBack).semantics { contentDescription = "Back to $back" }
                        .padding(top = 12.dp, bottom = 12.dp, end = 16.dp))
            }
            actions()
        }
        if (title != null) Row(
            if (onTitle != null) Modifier.clip(SmallShape).clickable(onClickLabel = "Switch kit", onClick = onTitle) else Modifier,
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(title, fontSize = TextHero, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (onTitle != null) Text("▾", color = Primary, fontSize = TextTitle, fontWeight = FontWeight.Bold)
        }
        if (!sub.isNullOrEmpty()) Text(sub, color = subColour, fontSize = TextSmall, modifier = Modifier.padding(top = 3.dp))
    }
}

/** A quiet action on the header's back line: "Edit", "Done", "🖨 Print". */
@Composable
internal fun HeadAction(text: String, colour: Color = Primary, onClick: () -> Unit) =
    Text(text, color = colour, fontSize = TextLink, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.clip(PillShape).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 12.dp))

/** A plain row on the page with a thin line under it: something round to tick, a name, and a reason under it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LineRow(
    title: String, sub: String? = null, modifier: Modifier = Modifier, titleColour: Color = TextMain, subColour: Color = Muted,
    strike: Boolean = false, divider: Boolean = true, onClick: (() -> Unit)? = null, onHold: (() -> Unit)? = null,
    lead: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().then(if (onClick != null || onHold != null) Modifier.combinedClickable(onLongClick = onHold, onClick = onClick ?: {}) else Modifier)
                .heightIn(min = 48.dp).padding(horizontal = 2.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            lead?.invoke()
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = TextBody, color = titleColour, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    textDecoration = if (strike) TextDecoration.LineThrough else null)
                if (!sub.isNullOrEmpty()) Text(sub, fontSize = TextSmall, color = subColour, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
            }
            trailing?.invoke()
        }
        if (divider) HorizontalDivider(color = Outline)
    }
}

/** "＋ Add a check": the blue link under a list. */
@Composable
internal fun AddLink(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Text(text, color = Primary, fontSize = TextBody, fontWeight = FontWeight.SemiBold,
        modifier = modifier.clip(SmallShape).clickable(onClick = onClick).padding(horizontal = 2.dp, vertical = 12.dp))

/** The small print at the foot of a page. */
@Composable
internal fun PageNote(text: String, modifier: Modifier = Modifier) =
    Text(text, color = Muted, fontSize = TextSmall, modifier = modifier.padding(top = 10.dp, bottom = 20.dp))

/** Nothing here yet, or it couldn't load: a line, why, and the one thing to do about it. */
@Composable
internal fun EmptyState(title: String, text: String? = null, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontSize = TextTitle, fontWeight = FontWeight.Bold, color = TextMain, textAlign = TextAlign.Center)
        if (text != null) Text(text, fontSize = TextLink, color = Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        if (action != null) WideButton(action, Modifier.padding(top = 20.dp), onClick = onAction)
    }
}

@Composable
internal fun NoVault() = EmptyState("Pick your vault in Settings", "Your notes, tasks and kits come from it.")

@Composable
internal fun LoadingLine(text: String = "Loading…") =
    Text(text, color = Muted, fontSize = TextBody, modifier = Modifier.padding(top = 12.dp))
