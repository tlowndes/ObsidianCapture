package uk.tomlowndes.capture

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Everything the pocket printer can print (print-tile-v1). [ask] tells the screen which printout to start on;
 * [sub] is the screen. Tickets and notes have no [sub]: they open Tasks and Vault.
 */
internal enum class Printable(val group: String, val icon: String, val title: String, val line: String, val sub: Sub?, val ask: String? = null) {
    DAILY("Today and this week", "🧾", "Daily slip", "Weather, calendar and to-dos", Sub.PRINT, "DAILY"),
    WEEK("Today and this week", "📅", "Week slip", "The week ahead, day by day", Sub.PRINT, "WEEK"),
    DAY_RECEIPT("Today and this week", "🧾", "Day receipt", "What you did today", Sub.DAY_RECEIPT),
    WEEK_RECEIPT("Today and this week", "🧾", "Weekly receipt", "What you did this week", Sub.DAY_RECEIPT, "RECEIPT_WEEK"),
    TICKETS("Tasks", "▤", "Tickets", "Tasks for the rail", null),
    QUEST("Tasks", "★", "Receipt Quest", "Today's side quest", Sub.RECEIPT_QUEST),
    LIST("Lists and notes", "☑", "A list", "From the vault, or type one", Sub.PRINT, "LIST"),
    KIT("Lists and notes", "🎒", "A kit or packing list", "Backpack, Car, Go bag…", Sub.PRINT, "KITS"),
    LAUNCH("Lists and notes", "↗", "Launch Pad list", "What to take today", Sub.LAUNCH_PAD, "LAUNCH"),
    NIGHT("Lists and notes", "☾", "Night Pad list", "What to get ready tonight", Sub.NIGHT_PAD, "NIGHT"),
    NOTE("Lists and notes", "📄", "A note", "Open one in Vault, then tap 🧾", null),
}

/** The Print section, opened from the Print tile on the Deck or in Hangar. */
@Composable
internal fun PrintSection(vault: Uri?, onOpen: (Printable) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val printer = remember { SlipPrinter.saved(ctx) }
    var waiting by remember { mutableStateOf(0) }
    LaunchedEffect(vault) {
        val uri = vault ?: return@LaunchedEffect
        waiting = withContext(Dispatchers.IO) { runCatching { RailStatus.load(ctx, uri).toPrint }.getOrDefault(0) }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Muted) }
            Text("Print", fontSize = TextTitle, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("🖨 " + (printer?.name ?: "No printer yet"), fontSize = TextSmall, color = Muted, maxLines = 1)
        }
        Printable.values().groupBy { it.group }.forEach { (group, items) ->
            Box(Modifier.padding(start = 2.dp, top = 18.dp, bottom = 8.dp)) { GroupLabel(group) }
            val shape = CardShape
            Column(Modifier.fillMaxWidth().clip(shape).background(Surface1).border(1.dp, Outline, shape)) {
                items.forEachIndexed { i, p ->
                    if (i > 0) HorizontalDivider(color = Outline)
                    Row(Modifier.fillMaxWidth().clickable { onOpen(p) }.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.icon, fontSize = TextTitle, textAlign = TextAlign.Center, modifier = Modifier.width(24.dp).clearAndSetSemantics { })
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(p.title, fontSize = TextBody)
                            Text(if (p == Printable.TICKETS && waiting > 0) "$waiting waiting for the rail" else p.line, fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 2.dp))
                        }
                        Text("›", fontSize = TextTitle, color = Muted, modifier = Modifier.clearAndSetSemantics { })
                    }
                }
            }
        }
        Box(Modifier.height(28.dp))
    }
}
