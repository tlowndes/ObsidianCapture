package uk.tomlowndes.capture

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val HM = DateTimeFormatter.ofPattern("HH:mm")

/** A Hangar tool that wants something: [text], and what its button says. */
private data class ToolNeed(val tool: HangarTool, val icon: String, val text: String)

/**
 * What needs you, on the Deck (daily-flow-v2). These were Hangar's Right now card, behind a dot on the bar: a med to
 * reorder, a Cool-off wait that's up, and the next Did I? check, which can be answered here. Only for tools in
 * Hangar, and nothing shows when nothing needs you.
 */
@Composable
internal fun DeckNeeds(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, refresh: Int, onOpen: (HangarTool) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val tools = remember(refresh) { Hangar.parse(prefs.hangarTools).orEmpty() }
    var reload by remember { mutableIntStateOf(0) }
    var did by remember { mutableStateOf<DidStatus?>(null) }
    var needs by remember { mutableStateOf<List<ToolNeed>>(emptyList()) }
    LaunchedEffect(vault, refresh, reload) {
        val uri = vault ?: return@LaunchedEffect
        did = if (HangarTool.DID_I !in tools) null
            else withContext(Dispatchers.IO) { runCatching { DidI.nextOpen(DidI.today(appVault(ctx, uri))) }.getOrNull() }
    }
    LaunchedEffect(vault, refresh) {
        val uri = vault ?: return@LaunchedEffect
        needs = if (HangarTool.REFILL !in tools && HangarTool.COOL_OFF !in tools) emptyList()
            else withContext(Dispatchers.IO) { runCatching { toolNeeds(appVault(ctx, uri), tools) }.getOrDefault(emptyList()) }
    }

    fun yes(s: DidStatus) {
        val uri = vault ?: return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        did = null
        scope.launch {
            val stamp = withContext(Dispatchers.IO) { runCatching { DidI.stamp(appVault(ctx, uri), s.check.name) } }
                .getOrElse { did = s; snack.showSnackbar("Couldn't save: ${it.message}"); return@launch }
            reload++
            DidWidgets.changed(ctx)
            if (snack.showSnackbar("${s.check.name} logged at ${stamp.time.format(HM)}", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                withContext(Dispatchers.IO) { runCatching { DidI.undo(appVault(ctx, uri), LocalDate.now(), stamp) } }
                reload++
                DidWidgets.changed(ctx)
            }
        }
    }

    val rows = mutableListOf<@Composable () -> Unit>()
    needs.forEach { n -> rows.add { NeedRow(n.icon, n.text, "Open", n.tool.colour(), onRow = { onOpen(n.tool) }) { onOpen(n.tool) } } }
    did?.let { s -> rows.add { NeedRow(s.check.emoji, s.check.question, "Yes", Green, onRow = { onOpen(HangarTool.DID_I) }) { yes(s) } } }
    if (rows.isNotEmpty()) Box(Modifier.padding(top = 10.dp)) { RowsCard(rows) }
}

private fun toolNeeds(v: Vault, tools: List<HangarTool>): List<ToolNeed> {
    val now = LocalDateTime.now()
    val today = now.toLocalDate()
    val out = mutableListOf<ToolNeed>()
    if (HangarTool.REFILL in tools) {
        val meds = Refill.load(v)
        val stamps = Refill.stamps(v, meds, today)
        meds.map { it to Refill.left(it, stamps) }.firstOrNull { (m, left) -> Refill.needsOrder(m, left, today) }
            ?.let { (m, left) -> out += ToolNeed(HangarTool.REFILL, HangarTool.REFILL.icon, "Reorder ${m.name} · $left left") }
    }
    if (HangarTool.COOL_OFF in tools) CoolOff.due(CoolOff.load(v), now).firstOrNull()
        ?.let { out += ToolNeed(HangarTool.COOL_OFF, HangarTool.COOL_OFF.icon, "Still want ${it.what}?") }
    return out
}

@Composable
private fun NeedRow(icon: String, text: String, button: String, colour: Color, onRow: () -> Unit, onButton: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onRow).padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Text(icon, fontSize = 16.sp)
        Text(text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(button, color = OnPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(CircleShape).background(colour).clickable(onClick = onButton).padding(horizontal = 16.dp, vertical = 8.dp))
    }
}
