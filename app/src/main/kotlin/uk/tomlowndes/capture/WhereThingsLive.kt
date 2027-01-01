package uk.tomlowndes.capture

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Where things live on the phone (where-things-live-v1). The state is the Deck layout, the Hangar list, the More
 * tiles and the Tasks views switched off, all in the vault config so Windows reads the same; the phone keeps its
 * own copy of the Hangar list and More tiles for screens that read them straight away.
 */
internal object PhonePlaces {
    fun load(ctx: Context, uri: Uri, prefs: AppPrefs): PlaceState =
        Places.load(appVault(ctx, uri), Hangar.parse(prefs.hangarTools), deckTiles(prefs))

    /** Saves [s] to the vault and the phone, then starts or stops what depends on the Hangar list. */
    fun save(ctx: Context, uri: Uri, prefs: AppPrefs, s: PlaceState, cut: Boolean = false, notebook: Boolean = false, print: Boolean = false, brief: Boolean = false, projects: Boolean = false, lent: Boolean = false) {
        val at = System.currentTimeMillis()
        Places.save(appVault(ctx, uri), s, at, cut, notebook, print, brief, projects, lent)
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

    /** Once per vault, after the cut: Projects goes on Hangar and the Deck (see [Places.withProjects]). */
    fun projectsOnce(ctx: Context, uri: Uri, prefs: AppPrefs) {
        val json = appVault(ctx, uri).read(DeckConfig.PATH)
        if (Places.projectsAdded(json) || !Places.cut(json)) return
        save(ctx, uri, prefs, Places.withProjects(load(ctx, uri, prefs)), projects = true)
    }

    /** Once per vault, after the cut: Lent Out joins the end of Hangar (see [Places.withLentOut]). */
    fun lentOnce(ctx: Context, uri: Uri, prefs: AppPrefs) {
        val json = appVault(ctx, uri).read(DeckConfig.PATH)
        if (Places.lentAdded(json) || !Places.cut(json)) return
        save(ctx, uri, prefs, Places.withLentOut(load(ctx, uri, prefs)), lent = true)
    }

    /** Once per vault, after the cut: the phone Deck takes its new usual order (see [DeckConfig.withFlow]). True when it just did. */
    fun flowOnce(ctx: Context, uri: Uri): Boolean {
        val v = appVault(ctx, uri)
        val json = v.read(DeckConfig.PATH)
        if (DeckConfig.flowed(json) || !Places.cut(json)) return false
        VaultIo.write(v, DeckConfig.PATH, DeckConfig.withFlow(json))
        return true
    }

    /** Once per vault, after the cut: Print and Drinks go on the Deck (print-tile-v1, see [Places.withPrint]). */
    fun printOnce(ctx: Context, uri: Uri, prefs: AppPrefs) {
        val json = appVault(ctx, uri).read(DeckConfig.PATH)
        if (Places.printAdded(json) || !Places.cut(json)) return
        save(ctx, uri, prefs, Places.withPrint(load(ctx, uri, prefs)), print = true)
    }

    /** Once per vault, after the cut: Daily Brief is switched back on (see [Places.withBrief]). */
    fun briefOnce(ctx: Context, uri: Uri, prefs: AppPrefs) {
        val json = appVault(ctx, uri).read(DeckConfig.PATH)
        if (Places.briefBack(json) || !Places.cut(json)) return
        save(ctx, uri, prefs, Places.withBrief(load(ctx, uri, prefs)), brief = true)
    }
}

/** Settings › What's on screen: every element with one word for where it is; tap it to change (settings-cleanup-v1). */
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
    val scope = rememberCoroutineScope()
    val writing = remember { Mutex() }
    // The switch moves at once. Saves queue, and each writes the newest state, so quick taps can't undo each other.
    fun set(e: Element, p: Lives) {
        val uri = vault ?: return
        state = state?.with(e, p) ?: return
        scope.launch {
            val r = writing.withLock { state?.let { s -> withContext(Dispatchers.IO) { runCatching { PhonePlaces.save(ctx, uri, prefs, s) } } } }
            r?.onFailure { reload++; snack.showSnackbar("Couldn't save: ${it.message}") }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        PageHead("What's on screen", onBack)
        Text("Tap + Deck to put a tool on the Deck. Tap a name to switch it off.", color = Muted, fontSize = TextSmall, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        val s = state
        if (vault == null) { NoVault(); return@Column }
        if (s == null) { LoadingLine(); return@Column }
        Element.GROUPS.forEach { g ->
            val rows = Element.values().filter { it.group == g && it != Element.PLAN && s.on(it) }
            if (rows.isEmpty()) return@forEach
            Box(Modifier.padding(start = 2.dp, top = 18.dp, bottom = 8.dp)) { GroupLabel(g) }
            Column(Modifier.fillMaxWidth().clip(CardShape).background(Surface1).border(1.dp, Outline, CardShape)) {
                rows.forEachIndexed { i, e ->
                    if (i > 0) HorizontalDivider(color = Outline)
                    PlaceRow(e, s.place(e), tucked = s.tucked(e), onSet = { p -> set(e, p) }) { editing = e }
                }
            }
        }
        val off = Element.values().filter { !s.on(it) }
        if (off.isNotEmpty()) {
            Box(Modifier.padding(start = 2.dp, top = 18.dp, bottom = 8.dp)) { GroupLabel("Off") }
            Row(Modifier.fillMaxWidth().clip(CardShape).background(Surface1).border(1.dp, Outline, CardShape).clickable { showOff = !showOff }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("${off.size} switched off" + if (showOff) "" else " · " + off.take(3).joinToString(", ") { it.label } + if (off.size > 3) "…" else "",
                    fontSize = TextSmall, color = Muted, modifier = Modifier.weight(1f))
                Text(if (showOff) "Hide" else "Show ›", fontSize = TextLink, fontWeight = FontWeight.SemiBold, color = Primary)
            }
            if (showOff) Column(Modifier.padding(top = 8.dp).fillMaxWidth().clip(CardShape).background(Surface1).border(1.dp, Outline, CardShape)) {
                off.forEachIndexed { i, e ->
                    if (i > 0) HorizontalDivider(color = Outline)
                    PlaceRow(e, Lives.OFF) { editing = e }
                }
            }
        }
        Text("Heads Up works on the phone only. Switching something off keeps its notes in the vault.",
            color = Muted, fontSize = TextCaption, modifier = Modifier.padding(top = 14.dp, bottom = 28.dp))
    }
    editing?.let { e -> PlaceSheet(vault, prefs, snack, e, onDone = { editing = null; reload++ }) { editing = null } }
}

/**
 * One element: icon, name, and where it is. A Hangar tool has a Hangar / + Deck switch (print-tile-v1); the rest show
 * one coloured word. Tapping the row opens the full choice, with Off. [tucked] when Arrange the Deck hid its section:
 * switching it on brings that back.
 */
@Composable
private fun PlaceRow(e: Element, p: Lives, tucked: Boolean = false, onSet: ((Lives) -> Unit)? = null, onClick: () -> Unit) {
    val on = p != Lives.OFF
    val alwaysOn = e == Element.NEXT_STEP && !tucked
    // The next step has no Off, so there is no choice to open: a tap just brings it back.
    Row(Modifier.fillMaxWidth().clickable(enabled = !alwaysOn) { if (e == Element.NEXT_STEP) onSet?.invoke(Lives.MAIN) else onClick() }.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(e.icon, fontSize = TextTitle, color = if (on) TextMain else Muted, modifier = Modifier.width(30.dp))
        Text(e.label, fontSize = TextBody, color = if (on) TextMain else Muted, modifier = Modifier.weight(1f))
        val word = if (tucked) "Hidden" else e.pill(p)
        val (fg, bg) = when (if (tucked) Lives.OFF else p) {
            Lives.HANGAR -> Primary to PrimaryTint
            Lives.BOTH, Lives.MAIN -> Green to Green.copy(alpha = 0.14f)
            Lives.OFF -> Muted to Surface2
        }
        if (onSet != null && e.hangarOk) DeckSwitch(e.label, p == Lives.BOTH && !tucked) { onSet(if (it) Lives.BOTH else Lives.HANGAR) }
        else if (alwaysOn) Text(word, fontSize = TextCaption, color = Muted)
        else {
            Text(word, fontSize = TextCaption, fontWeight = FontWeight.SemiBold, color = fg,
                modifier = Modifier.clip(CircleShape).background(bg).padding(horizontal = 10.dp, vertical = 3.dp))
            Text("›", fontSize = TextTitle, color = Muted, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/** Hangar | + Deck: one tap either way (print-tile-v1). */
@Composable
private fun DeckSwitch(label: String, onDeck: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.clip(CircleShape).border(1.dp, Outline, CircleShape)) {
        listOf(false to "Hangar", true to "+ Deck").forEach { (deck, word) ->
            val picked = deck == onDeck
            Text(word, fontSize = TextCaption, fontWeight = FontWeight.SemiBold,
                color = if (!picked) Muted else if (deck) Green else Primary,
                modifier = Modifier.background(if (!picked) Color.Transparent else if (deck) Green.copy(alpha = 0.14f) else PrimaryTint)
                    .clickable { if (!picked) onChange(deck) }
                    .semantics { contentDescription = if (deck) "$label: Hangar and Deck" else "$label: Hangar only"; selected = picked }
                    .padding(horizontal = 12.dp, vertical = 12.dp))
        }
    }
}

/** Tap a row, or long-press a Hangar tile: Off, Hangar only, or Hangar + Deck (settings-cleanup-v1, deck-tools-v1). */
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
            Text("${e.icon} ${e.label}", fontSize = TextTitle, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
            val s = state ?: return@Column
            val now = s.place(e)
            e.choices.forEach { p ->
                val words = when (p) {
                    Lives.OFF -> "Off" to "Hidden everywhere. Its notes stay in the vault."
                    Lives.HANGAR -> "Hangar only" to "A Hangar tile, nothing on the Deck."
                    Lives.BOTH -> "Hangar + ${e.mainShort}" to e.bothWords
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
                    Text(if (picked) "●" else "○", color = if (picked) Primary else Muted, fontSize = TextBody, modifier = Modifier.width(28.dp))
                    Column(Modifier.weight(1f)) {
                        Text(words.first, fontSize = TextBody, fontWeight = FontWeight.SemiBold)
                        Text(words.second, fontSize = TextCaption, color = Muted)
                    }
                }
            }
            if (e.hangarOk) Text("To move a tile, hold it and drag.", fontSize = TextCaption, color = Muted, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
