package uk.tomlowndes.capture

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

/** Routines (build-queue T6): each routine with its length; tap to play it step by step. */
@Composable
internal fun RoutinesCard(list: List<Routine>, onPlay: (Routine) -> Unit) {
    if (list.isEmpty()) return
    DeckCard {
        CardHead("Routines")
        list.forEach { r ->
            HorizontalDivider(color = Outline)
            Row(Modifier.fillMaxWidth().clickable { onPlay(r) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(r.steps.firstOrNull()?.emoji?.ifEmpty { null } ?: "▶", fontSize = TextBody, modifier = Modifier.padding(end = 10.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.name, fontSize = TextSmall)
                    Text("${r.steps.size} steps · ${TaskRules.minutesLabel(r.minutes)}", fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted)
                }
                Text("▶ Start", fontSize = TextCaption, color = Primary, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).background(PrimaryTint).padding(horizontal = 10.dp, vertical = 4.dp))
            }
        }
    }
}

/** Daily highlights (build-queue T4): a passage from your reading, with Open note, ♡ Keep and Next. */
@Composable
internal fun HighlightsCard(p: Passage, index: Int, count: Int, onOpen: () -> Unit, onKeep: () -> Unit, onNext: () -> Unit) {
    DeckCard {
        CardHead("From your reading", "${index + 1} of $count")
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
            Text("“${p.text}”", fontSize = TextBody, fontStyle = FontStyle.Italic, lineHeight = 22.sp,
                fontFamily = FontFamily.Serif)
            Text(p.title, fontSize = TextCaption, fontFamily = FontFamily.Monospace, color = Muted, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DeckButton("Open note", primary = false, modifier = Modifier.weight(1f), onClick = onOpen)
                DeckButton("♡ Keep", primary = false, modifier = Modifier.weight(1f), onClick = onKeep)
                DeckButton("Next", primary = true, modifier = Modifier.weight(1f), onClick = onNext)
            }
        }
    }
}

