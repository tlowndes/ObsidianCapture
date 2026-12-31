package uk.tomlowndes.capture.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import uk.tomlowndes.capture.Element
import uk.tomlowndes.capture.Lives
import uk.tomlowndes.capture.PlaceState
import uk.tomlowndes.capture.Places
import uk.tomlowndes.capture.TaskLists
import uk.tomlowndes.capture.TaskViews
import uk.tomlowndes.capture.Vault
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Where things live on Windows (where-things-live-v1): the same list as the phone's Settings page, saved to the
 * vault config so a change on one shows on the other. Windows makes the one-off move if it
 * reads the vault before the phone has.
 */
internal object DeskPlaces {
    fun moveOnce(v: Vault) {
        val json = v.read(uk.tomlowndes.capture.DeckConfig.PATH)
        // Wait for the phone's Hangar list and More tiles, so the move starts from what you actually use.
        // In practice the phone makes the move first.
        if (Places.moved(json) || uk.tomlowndes.capture.DeckConfig.hangar(json) == null || Places.tiles(json) == null) return
        Places.save(v, Places.migrated(Places.state(json)))
    }

    /** The Hangar cut (declutter-v1), if the phone hasn't made it yet. Waits for the one-off move first. */
    fun cutOnce(v: Vault) {
        val json = v.read(uk.tomlowndes.capture.DeckConfig.PATH)
        if (Places.cut(json) || !Places.moved(json)) return
        Places.save(v, Places.decluttered(Places.state(json)), cut = true)
    }
}

@Composable
internal fun PlacesSection(state: AppState) {
    var s by remember { mutableStateOf<PlaceState?>(null) }
    LaunchedEffect(state.vault, state.changes) { s = state.vault?.let { v -> state.io { Places.load(v) } } }
    fun set(e: Element, p: Lives) {
        val v = state.vault ?: return
        val now = s ?: return
        val next = now.with(e, p)
        s = next
        state.scope.launch { state.io("Couldn't save what's in the app") { Places.save(v, next) }; state.changed() }
    }
    var showOff by remember { mutableStateOf(false) }
    Text("WHAT'S IN THE APP", fontSize = 12.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold, color = Muted, modifier = Modifier.padding(top = 26.dp, bottom = 4.dp))
    Sub("Same list as your phone. A change on one shows on the other.", Modifier.padding(bottom = 6.dp))
    val st = s
    if (st == null) { Sub("Pick a vault first."); return }
    @Composable
    fun row(e: Element) {
        val p = st.place(e)
        val on = p != Lives.OFF
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(e.icon, fontSize = 15.sp, color = if (on) TextMain else Muted, modifier = Modifier.width(30.dp))
            Column(Modifier.weight(1f)) {
                Text(e.label, fontSize = 14.sp, color = if (on) TextMain else Muted)
                if (e.tool in PHONE_ONLY) Text("Phone only", fontSize = 12.sp, color = Muted)
            }
            if (e == Element.NEXT_STEP) Sub("Always on")
            else e.choices.forEachIndexed { i, c ->
                if (i > 0) Spacer(Modifier.width(6.dp))
                val label = when (c) { Lives.OFF -> "Off"; Lives.HANGAR -> "Hangar"; Lives.BOTH -> if (e.deckTile) "Hangar + phone Deck" else "Hangar + " + e.mainShort; else -> "On" }
                Chip(label, p == c || (c == Lives.BOTH && p == Lives.MAIN), small = true) { set(e, c) }
            }
        }
    }
    Element.GROUPS.forEach { g ->
        val rows = Element.values().filter { it.group == g && st.on(it) }
        if (rows.isEmpty()) return@forEach
        Text(g.uppercase(Locale.UK), fontSize = 12.sp, letterSpacing = 1.1.sp, color = Faint, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
        rows.forEach { row(it) }
    }
    val off = Element.values().filter { !st.on(it) }
    if (off.isNotEmpty()) {
        Text("OFF", fontSize = 12.sp, letterSpacing = 1.1.sp, color = Faint, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
        Row(Modifier.fillMaxWidth().hand().clickable { showOff = !showOff }.padding(vertical = 6.dp)) {
            Sub("${off.size} switched off" + if (showOff) "" else " · " + off.take(3).joinToString(", ") { it.label } + if (off.size > 3) "…" else "", Modifier.weight(1f))
            Sub(if (showOff) "Hide" else "Show ›")
        }
        if (showOff) off.forEach { row(it) }
    }
}

private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
private val MON = DateTimeFormatter.ofPattern("MMM", Locale.UK)
private val MONTH = DateTimeFormatter.ofPattern("MMMM", Locale.UK)

