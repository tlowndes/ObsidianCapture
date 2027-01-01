package uk.tomlowndes.capture

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t -> ToolTile(t, tileStatus(status(t)), Modifier.weight(1f), picked = t == HangarTool.PRINT) { onOpen(t) } }
                repeat(4 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** One tool as a tile, the same on the Deck and in Hangar. [picked] is the blue-edged one: Print on the Deck. */
@Composable
internal fun ToolTile(t: HangarTool, status: String, modifier: Modifier, picked: Boolean = false, onClick: () -> Unit) {
    ToolTileBody(t, status, modifier.clip(CardShape).background(if (picked) NextBg else Surface1).border(if (picked) 2.dp else 1.dp, if (picked) Primary else Outline, CardShape).clickable(onClick = onClick))
}

@Composable
internal fun ToolTileBody(t: HangarTool, status: String, modifier: Modifier) {
    Column(
        modifier.heightIn(min = 96.dp).padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        // Launch Pad's arrow is a thin character next to the others, so it's drawn bigger and bolder.
        val thin = t == HangarTool.LAUNCH_PAD
        Text(t.icon, fontSize = if (thin) TextHero else TextTitle, fontWeight = if (thin) FontWeight.Black else null, color = t.colour(), modifier = Modifier.clearAndSetSemantics { })
        Text(t.title, fontSize = TextSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, lineHeight = 15.sp, textAlign = TextAlign.Center)
        if (status.isNotEmpty()) Text(status, fontSize = TextCaption, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}
