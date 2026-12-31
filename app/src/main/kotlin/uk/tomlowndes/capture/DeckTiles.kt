package uk.tomlowndes.capture

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The Hangar tools set to Hangar + Deck, as last saved on this phone. The vault config has the same list. */
internal fun deckTiles(prefs: AppPrefs): List<HangarTool> =
    prefs.deckTiles?.let { Hangar.parse(it) } ?: listOf(HangarTool.TICKET_RAIL)

/**
 * The Deck's Tools group (deck-tools-v1): the tools set to Hangar + Deck, four to a row, each with its short status.
 * Hidden when none are picked. Edit opens What's on screen.
 */
@Composable
internal fun DeckToolTiles(vault: Uri?, prefs: AppPrefs, tools: List<HangarTool>, refresh: Int, onEdit: () -> Unit, onOpen: (HangarTool) -> Unit) {
    if (tools.isEmpty()) return
    val status = rememberToolStatus(vault, prefs, tools, refresh)
    SectionLabel("Tools", "Edit ›", onEdit)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tools.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t -> DeckToolTile(t, status(t).let { (full, short) -> short.ifEmpty { full.takeIf { it.length <= 14 }.orEmpty() } }, Modifier.weight(1f).fillMaxHeight()) { onOpen(t) } }
                repeat(4 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun DeckToolTile(t: HangarTool, status: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.clip(shape).background(Surface1).border(1.dp, Outline, shape).clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(t.icon, fontSize = TextTitle, color = t.colour(), modifier = Modifier.clearAndSetSemantics { })
        Text(t.title, fontSize = TextSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
        if (status.isNotEmpty()) Text(status, fontSize = TextCaption, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}
