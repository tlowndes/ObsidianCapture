package uk.tomlowndes.capture.desktop

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.tomlowndes.capture.FileVault
import uk.tomlowndes.capture.HangarTool
import uk.tomlowndes.capture.IdeaStore
import uk.tomlowndes.capture.ReadStore
import uk.tomlowndes.capture.VaultWriter
import java.awt.Desktop
import java.io.File
import java.net.URI
import java.net.URLEncoder

/** obsidian:// link for [path] inside the vault named [vaultName]. Spaces are %20; the .md is dropped. */
fun obsidianOpenUrl(vaultName: String, path: String): String {
    fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    return "obsidian://open?vault=${enc(vaultName)}&file=${enc(path.removeSuffix(".md"))}"
}

enum class Tab { DECK, TASKS, UPCOMING, PROJECTS, VAULT, READ, FIND, SETTINGS, WEEKLY, ROUTINES, JOBS, JARVIS, HOME, INBOX, PEOPLE, HANGAR }

/** Everything the windows share: the vault, settings, and a nudge to reload when the vault changed elsewhere. */
class AppState(val prefs: DesktopPrefs) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val snack = SnackbarHostState()

    var vault by mutableStateOf(prefs.vault?.takeIf { it.isDirectory }?.let(::FileVault))
        private set
    var tab by mutableStateOf(Tab.DECK)
    /** The Settings page open on the left. */
    var settingsPage by mutableStateOf(SettingsPage.GENERAL)
    /** A project to open when the Projects tab next shows (from the Projects card on Deck). */
    var openProject by mutableStateOf<String?>(null)
    /** The focus timer started from Deck; it keeps running while you switch tabs. */
    var focus by mutableStateOf<FocusRun?>(null)
    /** The routine running from the Routines pane; it keeps going while you switch tabs. */
    var routine by mutableStateOf<RoutineRun?>(null)
    var windowVisible by mutableStateOf(true)
    /** Narrow mode: the full sidebar popped open over the page (Ctrl+B or the ☰ on the rail). */
    var railOpen by mutableStateOf(false)
    /** A Deck dialog asked for from elsewhere (Hangar tiles): "plan", "learn" or "habits". The Deck picks it up and clears it. */
    var deckRequest by mutableStateOf<String?>(null)
    var quickVisible by mutableStateOf(false)
    /** The next quick-capture window opens on a link. Cleared when that window closes. */
    var quickAsLink by mutableStateOf(false)
    /** Kits dialog opened from the Deck row. */
    var kitsOpen by mutableStateOf(false)
    /** Bumped when notes may have changed outside the open tab (window refocused, quick capture saved). */
    var changes by mutableIntStateOf(0)
        private set
    /** The quick capture shortcut, and whether Windows refused it (another app has it). */
    var hotkeyLabel by mutableStateOf(prefs.hotkey)
    var hotkeyFailed by mutableStateOf(false)
    /** Jarvis chats and the microphone, made the first time Jarvis is opened. */
    private var jarvisSession: JarvisSession? = null
    val jarvis: JarvisSession get() = jarvisSession ?: JarvisSession(this).also { jarvisSession = it }
    val jarvisOrNull: JarvisSession? get() = jarvisSession
    /** A Print summary sheet to show (from the Vault reader or a Jarvis chat). */
    var printSummaryOf by mutableStateOf<PrintSource?>(null)
    /** The Daily Slip dialog (Deck 🧾, Ctrl+P on Deck, tray menu). */
    var slipOpen by mutableStateOf(false)
    /** Open the Daily Slip window on List with the clipboard text (tray › Print clipboard, printables-v1). */
    var slipClipboard by mutableStateOf(false)
    /** Bumped by Ctrl+P while the Daily Slip is open, to print it. */
    var slipPrint by mutableIntStateOf(0)
    /** Shows a Windows notification from the tray icon. */
    var notify: (String, String) -> Unit = { _, _ -> }
    /** Counts for the sidebar. */
    var overdue by mutableIntStateOf(0)
    var activeProjects by mutableIntStateOf(0)
    var unread by mutableIntStateOf(0)
    /** Emails that need Tom, from the box digest (Stage 4). */
    var inboxOpen by mutableIntStateOf(0)
    /** Hangar's tools in the order shared with the phone, and what needs you (hangar-windows-v1). Null until the phone shares one. */
    var hangar by mutableStateOf<DeskHangar?>(null)
    /** The Hangar tool open on the Hangar page, or null for the grid. */
    var hangarTool by mutableStateOf<HangarTool?>(null)
    /** Tags for the sidebar under Tasks (Work, Personal, then the most used), and the one the Tasks pane is filtered by. */
    var tagCounts by mutableStateOf<List<Pair<String, Int>>>(emptyList())
    var taskTag by mutableStateOf<String?>(null)
    /** Tasks pane filtered to one note's tasks (from a note in Vault). */
    var taskNote by mutableStateOf<String?>(null)
    /** The note open in the Vault pane. */
    var vaultNote by mutableStateOf<String?>(null)

    fun setVault(dir: File) {
        prefs.vault = dir
        vault = FileVault(dir)
        changed()
    }

    fun changed() { changes++ }

    fun writer() = vault?.let {
        VaultWriter(it, File(prefs.cacheDir, "vault-tasks.json"), guardDir = if (prefs.quickGuard) File(prefs.cacheDir, "quick-task-copies") else null,
            printFile = File(prefs.cacheDir, "printed-tickets.json"), tickFile = File(prefs.cacheDir, "recent-ticks.txt"))
    }
    fun readStore() = vault?.let { ReadStore(it) }
    fun ideaStore() = vault?.let { IdeaStore(it, prefs) }

    /** Runs [work] off the UI thread; shows its failure as a message. Returns null on failure. */
    suspend fun <T> io(failure: String = "Failed", work: () -> T): T? =
        withContext(Dispatchers.IO) { runCatching(work) }.onFailure { say("$failure: ${it.message}") }.getOrNull()

    fun openProjects(title: String?) { openProject = title; tab = Tab.PROJECTS }

    /** An article the Read pane should open next (from the Deck's Daily highlights). */
    var readOpen by mutableStateOf<uk.tomlowndes.capture.ReadRef?>(null)
    fun openArticle(ref: uk.tomlowndes.capture.ReadRef) { readOpen = ref; tab = Tab.READ }

    fun say(msg: String) { scope.launch { snack.showSnackbar(msg, withDismissAction = false) } }

    /** Shows [msg] with Undo; runs [undo] if it's pressed. */
    fun offerUndo(msg: String, undo: suspend () -> Unit) {
        scope.launch {
            if (snack.showSnackbar(msg, "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) undo()
        }
    }

    /** Opens a vault note in Obsidian (obsidian://open), or the URL in the browser. */
    fun openInObsidian(path: String) {
        val v = prefs.vault ?: return
        browse(obsidianOpenUrl(v.name, path))
    }

    fun browse(url: String) {
        runCatching { Desktop.getDesktop().browse(URI(url)) }.onFailure { say("Couldn't open it: ${it.message}") }
    }
}
