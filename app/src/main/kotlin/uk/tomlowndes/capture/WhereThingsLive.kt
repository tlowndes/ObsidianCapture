package uk.tomlowndes.capture

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Where things live on the phone (where-things-live-v1). The state is the Deck layout, the Hangar list, the More
 * tiles and the Tasks views switched off, all in the vault config so Windows reads the same; the phone keeps its
 * own copy of the Hangar list and More tiles for screens that read them straight away.
 */
internal object PhonePlaces {
    fun load(ctx: Context, uri: Uri, prefs: AppPrefs): PlaceState =
        Places.load(appVault(ctx, uri), Hangar.parse(prefs.hangarTools), deckTiles(prefs))

    /** Saves [s] to the vault and the phone, then starts or stops what depends on the Hangar list. */
    fun save(ctx: Context, uri: Uri, prefs: AppPrefs, s: PlaceState, cut: Boolean = false, notebook: Boolean = false) {
        val at = System.currentTimeMillis()
        Places.save(appVault(ctx, uri), s, at, cut, notebook)
        prefs.hangarTools = Hangar.format(s.hangar)
        prefs.deckTiles = Hangar.format(s.tiles)
        prefs.hangarAt = at
        hangarChanged(ctx, prefs, s.hangar)
    }

    /**
     * Once per vault: the move that comes with this version (see [Places.migrated]). Every element that was on stays on.
     * Windows makes the same move if it gets there first.
     */
    fun moveOnce(ctx: Context, uri: Uri, prefs: AppPrefs) {
        val v = appVault(ctx, uri)
        if (Places.moved(v.read(DeckConfig.PATH))) return
        save(ctx, uri, prefs, Places.migrated(load(ctx, uri, prefs)))
    }

    /**
     * Once per vault: the Hangar cut (declutter-v1, see [Places.decluttered]). Runs after [moveOnce], so the cut starts
     * from the move's result. Windows reads the same vault config, so it shows five tools too.
     */
    fun cutOnce(ctx: Context, uri: Uri, prefs: AppPrefs) {
        val v = appVault(ctx, uri)
        val json = v.read(DeckConfig.PATH)
        if (Places.cut(json) || !Places.moved(json)) return
        save(ctx, uri, prefs, Places.decluttered(load(ctx, uri, prefs)), cut = true)
    }

    /** Once per vault, after the cut: Notebook joins the end of Hangar (paper-planner-v1, see [Places.withNotebook]). */
    fun notebookOnce(ctx: Context, uri: Uri, prefs: AppPrefs) {
        val json = appVault(ctx, uri).read(DeckConfig.PATH)
        if (Places.notebookAdded(json) || !Places.cut(json)) return
        save(ctx, uri, prefs, Places.withNotebook(load(ctx, uri, prefs)), notebook = true)
    }
}

/** Settings › What's in the app: every element with one word for where it is; tap it to change (settings-cleanup-v1). */
@Composable
fun PlacesScreen(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var state by remember { mutableStateOf<PlaceState?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Element?>(null) }
    var showOff by remember { mutableStateOf(false) }
    LaunchedEffect(vault, reload) {
        val uri = vault ?: return@LaunchedEffect
        state = withContext(Dispatchers.IO) { runCatching { PhonePlaces.load(ctx, uri, prefs) }.getOrNull() }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Muted) }
            Text("What's in the app", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Text("Tap anything to switch it off or move it.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        val s = state
        if (vault == null) { Text("Pick your vault in Settings first.", color = Muted); return@Column }
        if (s == null) { Text("Loading…", color = Muted); return@Column }
        Element.GROUPS.forEach { g ->
            val rows = Element.values().filter { it.group == g && it != Element.PLAN && s.on(it) }
            if (rows.isEmpty()) return@forEach
            Box(Modifier.padding(top = 16.dp, bottom = 4.dp)) { GroupLabel(g) }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1)) {
                rows.forEachIndexed { i, e ->
                    if (i > 0) HorizontalDivider(color = Outline)
                    PlaceRow(e, s.place(e).let { if (it == Lives.BOTH && e.hangarOnly) Lives.HANGAR else it }) { editing = e }
                }
            }
        }
        val off = Element.values().filter { !s.on(it) }
        if (off.isNotEmpty()) {
            Box(Modifier.padding(top = 16.dp, bottom = 4.dp)) { GroupLabel("Off") }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1).clickable { showOff = !showOff }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("${off.size} switched off" + if (showOff) "" else " · " + off.take(3).joinToString(", ") { it.label } + if (off.size > 3) "…" else "",
                    fontSize = 13.sp, color = Muted, modifier = Modifier.weight(1f))
                Text(if (showOff) "Hide" else "Show ›", fontSize = 13.sp, color = Muted)
            }
            if (showOff) Column(Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1)) {
                off.forEachIndexed { i, e ->
                    if (i > 0) HorizontalDivider(color = Outline)
                    PlaceRow(e, Lives.OFF) { editing = e }
                }
            }
        }
        Text("Heads Up works on the phone only. Switching something off keeps its notes in the vault.",
            color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp, bottom = 28.dp))
    }
    editing?.let { e -> PlaceSheet(vault, prefs, snack, e, onDone = { editing = null; reload++ }) { editing = null } }
}

/** Tools whose only spot outside Hangar was a More tile. The phone's Deck has none now, so here they're Hangar or off. */
private val Element.hangarOnly get() = tool != null && view == null && (card == null || card == HomeCard.LEARN)

/** One element: icon, name, and one coloured word for where it is. Tap to change. */
@Composable
private fun PlaceRow(e: Element, p: Lives, onClick: () -> Unit) {
    val on = p != Lives.OFF
    val alwaysOn = e == Element.NEXT_STEP
    Row(Modifier.fillMaxWidth().clickable(enabled = !alwaysOn, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(e.icon, fontSize = 17.sp, color = if (on) TextMain else Muted, modifier = Modifier.width(30.dp))
        Text(e.label, fontSize = 14.5.sp, color = if (on) TextMain else Muted, modifier = Modifier.weight(1f))
        val word = e.pill(p)
        val (fg, bg) = when (p) {
            Lives.HANGAR -> Primary to PrimaryTint
            Lives.BOTH, Lives.MAIN -> Green to Green.copy(alpha = 0.14f)
            Lives.OFF -> Muted to Surface2
        }
        if (alwaysOn) Text(word, fontSize = 12.5.sp, color = Muted)
        else {
            Text(word, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = fg,
                modifier = Modifier.clip(CircleShape).background(bg).padding(horizontal = 10.dp, vertical = 3.dp))
            Text("›", fontSize = 18.sp, color = Muted, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/** Tap a row, or long-press a Hangar tile: Off, Hangar, or Hangar + main app (settings-cleanup-v1). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaceSheet(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, e: Element, onDone: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<PlaceState?>(null) }
    LaunchedEffect(vault) {
        val uri = vault ?: return@LaunchedEffect
        state = withContext(Dispatchers.IO) { runCatching { PhonePlaces.load(ctx, uri, prefs) }.getOrNull() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Surface2) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text("${e.icon} ${e.label}", fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
            val s = state ?: return@Column
            val now = s.place(e).let { if (it == Lives.BOTH && e.hangarOnly) Lives.HANGAR else it }
            e.choices.filter { it != Lives.BOTH || !e.hangarOnly }.forEach { p ->
                val words = when (p) {
                    Lives.OFF -> "Off" to "Hidden everywhere. Its notes stay in the vault."
                    Lives.HANGAR -> "Hangar" to "A Hangar tile only."
                    Lives.BOTH -> "Hangar + main app" to ("Also " + e.mainSpot.replaceFirstChar { it.lowercase(Locale.UK) } + ".")
                    Lives.MAIN -> "On" to e.mainSpot
                }
                val picked = p == now || (p == Lives.BOTH && now == Lives.MAIN)
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp))
                    .background(if (picked) PrimaryTint else Color.Transparent)
                    .border(1.dp, if (picked) Primary else Outline, RoundedCornerShape(14.dp))
                    .clickable {
                        val uri = vault ?: return@clickable
                        scope.launch {
                            withContext(Dispatchers.IO) { runCatching { PhonePlaces.save(ctx, uri, prefs, s.with(e, p)) } }
                                .onSuccess { onDone() }.onFailure { snack.showSnackbar("Couldn't save: ${it.message}") }
                        }
                    }.padding(14.dp), verticalAlignment = Alignment.Top) {
                    Text(if (picked) "●" else "○", color = if (picked) Primary else Muted, fontSize = 16.sp, modifier = Modifier.width(28.dp))
                    Column(Modifier.weight(1f)) {
                        Text(words.first, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(words.second, fontSize = 12.5.sp, color = Muted)
                    }
                }
            }
            if (e.hangarOk) Text("To move a tile, hold it and drag.", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
