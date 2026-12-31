package uk.tomlowndes.capture

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * The focus timer bar (one-home-v1): while a focus session runs or is paused, a slim bar sits above the tabs on every
 * screen. Tap it for the full timer. Hidden on the timer screen itself.
 */
@Composable
internal fun FocusBar(hidden: Boolean, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    var state by remember { mutableStateOf(Focus.state(ctx)) }
    LaunchedEffect(Unit) { while (true) { state = Focus.state(ctx); delay(1000) } }
    val s = state ?: return
    if (hidden) return
    val left = s.remaining() / 1000
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(PrimaryTint)
            .border(1.dp, NextBorder, RoundedCornerShape(14.dp)).clickable(onClick = onOpen).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(if (s.running) "▶" else "⏸", color = Primary, fontSize = TextBody)
        Text(s.task, fontSize = TextBody, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text("%d:%02d".format(left / 60, left % 60), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = Primary, fontSize = TextBody)
        Text("Open ›", color = Primary, fontSize = TextSmall)
    }
}
