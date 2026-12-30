package uk.tomlowndes.capture

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Screens opened from Flight Deck that sit over the tabs. */
enum class Sub { FOCUS, STUCK, HABITS, WEEKLY, JOBS, MIGRATE, SCAN, TRIAGE, SORT_NOTES, PLAN, ROUTINE, PRINT, CHORES, RECIPES, SNAP, LEARN, NOTEBOOK, INBOX, PEOPLE, ERRANDS, MEALS, DID_I, LAUNCH_PAD, HEADS_UP, TICKET_RAIL, RECEIPT_QUEST, NIGHT_PAD, COOL_OFF, REFILL, ERRAND_RUN, BRIEF, PLACES, FIND, DRINKS, DAY_RECEIPT }

enum class Tab(val label: String, val icon: String) {
    DECK("Deck", "◎"), CAPTURE("Capture", "＋"), TASKS("Tasks", "✓"), READ("Read", "📖"), VAULT("Vault", "🗂"), PROJECTS("Projects", "💡");

    companion object {
        /**
         * The bottom bar, with ＋ in the middle and Hangar at the end. Read later and Projects open from chips in
         * Vault, so they have no button of their own. CAPTURE opens Quick Capture (Task, Read later, Note).
         */
        val NAV = listOf(DECK, TASKS, VAULT)
    }
}

class MainActivity : ComponentActivity() {
    private val prefs by lazy { AppPrefs(this) }

    /** Set by notification and widget taps (a tab, plus the article for Read) and read by [App]. */
    private var openRequest by mutableStateOf<Pair<Tab, String?>?>(null)

    /** The vault sync runs here, apart from every screen: it fills the saved copies when the app opens or comes back. */
    override fun onStart() {
        super.onStart()
        prefs.vault?.let { VaultMirror.warm(applicationContext, it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Door Ink is gone: stop its 15-minute job on phones that had it on (a no-op everywhere else).
        runCatching { androidx.work.WorkManager.getInstance(this).cancelUniqueWork("door_ink") }
        // Sensory Dial is gone too: stop its 6-hourly sync.
        runCatching { androidx.work.WorkManager.getInstance(this).cancelUniqueWork("sensory_sync") }
        if (intent?.action == Intent.ACTION_SEND && sharedImage(intent)) {
            // An image goes to Snap anything (snap-anything-v1).
        } else if (intent?.action == Intent.ACTION_SEND && sharedCool(intent)) {
            // A shop page shared to "Cool-off" goes to Cool-off's add sheet (hangar-phase3).
        } else if (intent?.action == Intent.ACTION_SEND && sharedJob(intent)) {
            // A job ad goes to the Job co-pilot (job-copilot-v1).
        } else if (intent?.action == Intent.ACTION_SEND) {
            if (!toCapture(intent)) { handleShare(intent); return }
        } else readOpenRequest(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        // Quiet the day (quiet-day-v1): once per phone, then the reminders and Heads Up are planned again.
        if (!prefs.quietDayDone || !prefs.eveningWeekDone) {
            prefs.quietDayOnce()
            prefs.eveningWeekOnce()
            Reminders.scheduleAll(applicationContext, prefs)
            Thread { runCatching { HeadsAlarms.reschedule(applicationContext) } }.start()
        }
        // Fold the extra doors (fold-doors-v1): duplicate widgets leave the picker unless one is placed.
        Thread { WidgetFold.apply(applicationContext, prefs) }.start()
        setContent {
            CaptureTheme {
                App(prefs, openRequest) { openRequest = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_SEND && sharedImage(intent)) return
        if (intent.action == Intent.ACTION_SEND && sharedCool(intent)) return
        if (intent.action == Intent.ACTION_SEND && sharedJob(intent)) return
        if (intent.action == Intent.ACTION_SEND) toCapture(intent) else readOpenRequest(intent)
    }

    /** A page shared to the "Cool-off" share target opens Cool-off's add sheet with the link, name and any price filled in. */
    private fun sharedCool(i: Intent): Boolean {
        if (i.component?.className?.endsWith(".CoolOffShare") != true) return false
        CoolInbox.pending = CoolOff.fromShare(i.getStringExtra(Intent.EXTRA_TEXT).orEmpty(), i.getStringExtra(Intent.EXTRA_SUBJECT), java.time.LocalDateTime.now())
        openRequest = Tab.DECK to "cool"
        return true
    }

    /** A shared job ad (LinkedIn, Indeed…) opens Jobs with the Save job sheet, when Claude is on. */
    private fun sharedJob(i: Intent): Boolean {
        val url = ShareIntent.urlOf(i.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
        if (url.isBlank() || !JobCopilot.looksLikeJob(url) || claudeKey(this, prefs) == null) return false
        JobInbox.pending = url
        openRequest = Tab.VAULT to "jobs"
        return true
    }

    /** A shared image opens Snap anything with it. Returns false when the share isn't an image. */
    private fun sharedImage(i: Intent): Boolean {
        if (i.type?.startsWith("image/") != true) return false
        @Suppress("DEPRECATION")
        val uri = (if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            ?: return false
        SnapInbox.pending = uri
        openRequest = Tab.CAPTURE to "snap"
        return true
    }

    /**
     * Shared text that isn't just a link (a Gemini reply, a note) lands in Quick Capture as a Note.
     * Returns false for a link, which still goes to Read It Later.
     */
    private fun toCapture(i: Intent): Boolean {
        val text = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        if (ShareIntent.isPage(text)) return false
        prefs.setDraft("add", ShareIntent.captureDraft(prefs.draft("add"), text))
        openRequest = Tab.CAPTURE to NOTE
        return true
    }

    private fun readOpenRequest(i: Intent?) {
        if (i?.getStringExtra("tab") == "RAIL") { openRequest = Tab.DECK to "rail"; return }
        if (i?.getStringExtra("tab") == "DAY_RECEIPT") { openRequest = Tab.DECK to "receipt"; return }
        if (i?.getStringExtra("tab") == "DRINKS") { openRequest = Tab.DECK to "drinks"; return }
        if (i?.getStringExtra("tab") == "RECEIPT_QUEST") { openRequest = Tab.DECK to "quest"; return }
        if (i?.getStringExtra("tab") == "BRIEF") { openRequest = Tab.DECK to "brief"; return }
        if (i?.getStringExtra("tab") == "FOCUS") { openRequest = Tab.DECK to "focus"; return }
        if (i?.getStringExtra("tab") == "WEEKLY") { openRequest = Tab.DECK to "weekly"; return }
        if (i?.getStringExtra("tab") == "PLAN") { openRequest = Tab.DECK to "plan"; return }
        if (i?.getStringExtra("tab") == "ERRANDS") { openRequest = Tab.DECK to "errands"; return }
        // Hangar and Did I? from the app shortcuts, pinned shortcuts and the Did I? widget.
        if (i?.getStringExtra("tab") == "HANGAR") { openRequest = Tab.DECK to "hangar"; return }
        if (i?.getStringExtra("tab") == "DID_I") { openRequest = Tab.DECK to "didi"; return }
        // Launch Pad and Heads Up from their buzzes and pinned shortcuts. HEADS_SWITCH opens the Focus switch view.
        if (i?.getStringExtra("tab") == "LAUNCH_PAD") { openRequest = Tab.DECK to "launch"; return }
        if (i?.getStringExtra("tab") == "HEADS_UP") { openRequest = Tab.DECK to "heads"; return }
        if (i?.getStringExtra("tab") == "NIGHT_PAD") { openRequest = Tab.DECK to "night"; return }
        // Day to day (hangar-phase3): Cool-off and Refill buzzes, and pinned shortcuts.
        if (i?.getStringExtra("tab") == "COOL_OFF") { openRequest = Tab.DECK to "cool"; return }
        if (i?.getStringExtra("tab") == "REFILL") { openRequest = Tab.DECK to "refill"; return }
        if (i?.getStringExtra("tab") == "ERRAND_RUN") { openRequest = Tab.DECK to "run"; return }
        if (i?.getStringExtra("tab") == "HEADS_SWITCH") { openRequest = Tab.DECK to "heads_switch"; return }
        // flightdeck://launch, flightdeck://did and flightdeck://hangar, from an NFC tag by the door or a link.
        // flightdeck://clear/<id>: a Ticket Rail ticket read by the phone's own camera (ticket-rail-v1).
        if (i?.data?.scheme == TicketRail.SCHEME) {
            when (i.data?.host) {
                "clear" -> { TicketInbox.pending = TicketRail.parseLink(i.data.toString()); openRequest = Tab.DECK to "rail" }
                "rail" -> openRequest = Tab.DECK to "rail"
                // flightdeck://quest/<date>: a Receipt Quest slip (receipt-quest-v1).
                "quest" -> { QuestInbox.pending = ReceiptQuest.parseLink(i.data.toString()); openRequest = Tab.DECK to "quest" }
                "launch" -> openRequest = Tab.DECK to "launch"
                "night" -> openRequest = Tab.DECK to "night"
                "cool", "refill", "run" -> openRequest = Tab.DECK to i.data?.host
                "did" -> openRequest = Tab.DECK to "didi"
                "hangar" -> openRequest = Tab.DECK to "hangar"
                "heads" -> openRequest = Tab.DECK to "heads"
            }
            return
        }
        val tab = i?.getStringExtra("tab")?.let { name -> Tab.values().firstOrNull { it.name.equals(name, true) } } ?: return
        openRequest = tab to i.getStringExtra("slot")
    }

    /** Share-sheet entry: fetch the page, save it to Read It Later, then close. Shows a brief "Saving" screen. */
    private fun handleShare(i: Intent) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            CaptureTheme {
                Box(Modifier.fillMaxSize().background(Bg), contentAlignment = Alignment.Center) {
                    Text("Saving to Read It Later…", color = Muted, fontSize = 16.sp)
                }
            }
        }
        val text = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val url = ShareIntent.urlOf(text)
        val title = ShareIntent.pageTitle(text, i.getStringExtra(Intent.EXTRA_SUBJECT))
        val vault = prefs.vault
        lifecycleScope.launch {
            val msg = when {
                vault == null -> "Open Flight Deck once and pick your vault first"
                url.isBlank() -> "Nothing to save"
                // A recipe page (schema.org Recipe) is saved to Recipes instead (home-life-v1).
                withContext(Dispatchers.IO) { runCatching { Recipes.fetch(url).first?.let { r -> Recipes.save(appVault(applicationContext, vault), r); r.title } }.getOrNull() } != null ->
                    "Saved recipe to Recipes"
                else -> withContext(Dispatchers.IO) { runCatching { ReadLater.save(applicationContext, vault, url, title) } }
                    .fold({ if (it) "Saved page to Read It Later" else "Saved link only (couldn't fetch the page)" },
                        {
                            PhoneOutbox.keepLink(applicationContext, url, emptyList())
                            "Couldn't save that. It's kept on the phone and will be tried again."
                        })
            }
            Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
            finish()
        }
    }
}

/**
 * One screen: a tab, and what's open over it. Back walks a [Trail] of these, so it always goes to the screen you
 * came from (daily-flow-v2).
 */
internal data class Spot(
    val tab: Tab, val sub: Sub? = null, val settings: Boolean = false,
    /** The project open in Projects, and the article open in Read later. */
    val idea: String? = null, val article: ReadRef? = null,
)

/** With [Tab.CAPTURE]: open Quick Capture as a Note. Without it (the ＋ widget), the request is for the ＋ sheet. */
private const val NOTE = "note"

private fun wantsAdd(r: Pair<Tab, String?>?) = r != null && r.first == Tab.CAPTURE && (r.second == null || r.second == NOTE)

/** The tab a request lands on: a shared picture and the ＋ sheet open over the Deck. */
private fun tabFor(r: Pair<Tab, String?>?): Tab = when {
    r == null -> Tab.DECK
    r.first == Tab.CAPTURE -> Tab.DECK
    else -> r.first
}

/** The screen a request opens. From the Read widget the second part is the article's file name in the inbox. */
private fun placeFor(r: Pair<Tab, String?>?): Spot = Spot(
    tabFor(r), subFor(r?.second),
    article = if (r?.first == Tab.READ) r.second?.let { ReadRef(it, archived = false) } else null,
)

private fun subFor(slot: String?) = when (slot) {
    "focus" -> Sub.FOCUS
    "snap" -> Sub.SNAP
    "jobs" -> Sub.JOBS
    "errands" -> Sub.ERRANDS
    "weekly" -> Sub.WEEKLY
    // In the morning the Deck does the picking itself (daily-flow-v2); in the evening this is Shut down.
    "plan" -> if (DayPlan.isEvening(java.time.LocalDateTime.now())) Sub.PLAN else null
    "didi" -> Sub.DID_I
    "launch" -> Sub.LAUNCH_PAD
    "heads", "heads_switch" -> Sub.HEADS_UP
    "rail" -> Sub.TICKET_RAIL
    "quest" -> Sub.RECEIPT_QUEST
    "drinks" -> Sub.DRINKS
    "receipt" -> Sub.DAY_RECEIPT
    "night" -> Sub.NIGHT_PAD
    "cool" -> Sub.COOL_OFF
    "refill" -> Sub.REFILL
    "run" -> Sub.ERRAND_RUN
    "brief" -> Sub.BRIEF
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun App(prefs: AppPrefs, request: Pair<Tab, String?>?, onRequestHandled: () -> Unit) {
    val ctx = LocalContext.current
    var vault by remember { mutableStateOf(prefs.vault) }
    // Opened from a buzz, a widget or a shortcut: the Deck is behind it.
    var trail by remember { mutableStateOf(Trail(Spot(Tab.DECK)).let { t -> if (request == null || wantsAdd(request)) t else t.to(placeFor(request)) }) }
    val here = trail.here
    val tab = here.tab
    val sub = here.sub
    val settings = here.settings
    // Hangar opens as a pull-up sheet (hangar-menu-v1) over whatever is showing.
    var hangarOpen by remember { mutableStateOf(request?.second == "hangar") }
    fun go(p: Spot) { hangarOpen = false; trail = trail.to(p) }
    fun show(s: Sub) = go(Spot(trail.here.tab, s))
    fun back() { trail = trail.back() }
    // The ＋ sheet (daily-flow-v2) opens over any screen.
    var adding by remember { mutableStateOf(wantsAdd(request)) }
    var captureNote by remember { mutableStateOf(request?.second == NOTE) }
    // Settings straight to Quick Task backups (from the Tasks guard sheet); cleared when Settings closes.
    var settingsBackups by remember { mutableStateOf(false) }
    LaunchedEffect(settings) { if (!settings) settingsBackups = false }
    /** Heads Up opened from a Focus buzz shows the switch view; from Hangar it shows its settings. */
    var headsSwitch by remember { mutableStateOf(request?.second == "heads_switch") }
    // Which kit tab Launch Pad opens on, from a kit chip or tile (deck-pads-calendar-v1); null is Today.
    var launchKit by remember { mutableStateOf<String?>(null) }
    // Edit Deck sheet from the foot of the Deck (bottom-dock-v1 A); deckRev makes the Deck re-read its layout after.
    var editDeck by remember { mutableStateOf(false) }
    // Task peek (four-fixes-v1): long-press Tasks, or the ✓ pill on screens with no tab bar.
    var peek by remember { mutableStateOf(false) }
    var dueN by remember { mutableStateOf(0) }
    var deckRev by remember { mutableIntStateOf(0) }
    var routineName by remember { mutableStateOf<String?>(null) }
    fun startFocus(task: String, raw: String?, path: String?, minutes: Int) {
        Focus.start(ctx, task, raw, path, minutes)
        show(Sub.FOCUS)
    }
    /** Tasks filtered to one note (from a note in Vault), and whether Vault is in quick edit (no bottom bar). */
    var tasksNote by remember { mutableStateOf<String?>(null) }
    var vaultEditing by remember { mutableStateOf(false) }
    var unread by remember { mutableStateOf(0) }
    var jobsOpen by remember { mutableStateOf(0) }
    val snack = remember { SnackbarHostState() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // The Hangar dock (hangar-dock-v1): tools in Hangar's order, re-read when the sheet closes (Edit may have changed them).
    // Inbox, Home, Projects, Errands and Meals moved off the Deck into Hangar (hangar-dock-v2): added once to a Hangar set up before.
    remember {
        if (!prefs.hangarDeckToolsAdded) {
            Hangar.parse(prefs.hangarTools)?.let { prefs.hangarTools = Hangar.format(Hangar.withDeckTools(it)) }
            prefs.hangarDeckToolsAdded = true
        }
        // Daily Brief (daily-brief-v1): added once to the front of a Hangar set up before it existed.
        if (!prefs.hangarBriefAdded) {
            Hangar.parse(prefs.hangarTools)?.let { prefs.hangarTools = Hangar.format(listOf(HangarTool.BRIEF) + (it - HangarTool.BRIEF)) }
            prefs.hangarBriefAdded = true
        }
    }
    var dockTools by remember { mutableStateOf(Hangar.parse(prefs.hangarTools)) }
    var dockDots by remember { mutableStateOf(emptySet<HangarTool>()) }
    LaunchedEffect(vault, hangarOpen, sub) {
        if (hangarOpen) return@LaunchedEffect
        val uri = vault
        // Windows can reorder Hangar (hangar-windows-v1): take its order when it holds the same tools, and keep the
        // vault's copy up to date with the phone's otherwise.
        // Where things live (where-things-live-v1): the one-off move (Bills to Hangar only), then a list Windows
        // changed later than the phone did wins outright, tools added or removed there included.
        if (uri != null && prefs.hangarTools != null) withContext(Dispatchers.IO) { runCatching { PhonePlaces.moveOnce(ctx, uri, prefs); PhonePlaces.cutOnce(ctx, uri, prefs); PhonePlaces.notebookOnce(ctx, uri, prefs) } }
        val phone = Hangar.parse(prefs.hangarTools)
        if (uri != null && phone != null) withContext(Dispatchers.IO) {
            runCatching {
                val v = appVault(ctx, uri)
                val json = v.read(DeckConfig.PATH)
                val saved = Hangar.parse(DeckConfig.hangar(json))
                val vaultAt = Places.hangarAt(json)
                val now = Places.synced(phone, prefs.hangarAt, saved, vaultAt)
                if (now != phone) {
                    prefs.hangarTools = Hangar.format(now)
                    if (vaultAt > prefs.hangarAt) prefs.hangarAt = vaultAt
                    withContext(Dispatchers.Main) { hangarChanged(ctx, prefs, now) }
                }
                if (now != saved) DeckConfig.saveHangar(v, now)
                // More tiles live in the vault too, so Windows can set them.
                Places.tiles(json)?.let { t -> if (Hangar.format(t) != prefs.deckTiles) prefs.deckTiles = Hangar.format(t) }
            }
        }
        val t = Hangar.parse(prefs.hangarTools)
        dockTools = t
        uri ?: return@LaunchedEffect
        dockDots = withContext(Dispatchers.IO) { runCatching { dockNeeds(ctx, uri, prefs, t.orEmpty()) }.getOrDefault(emptySet()) }
    }
    fun openTool(t: HangarTool) {
        when (t) {
            HangarTool.DID_I -> show(Sub.DID_I)
            HangarTool.LAUNCH_PAD -> { launchKit = null; show(Sub.LAUNCH_PAD) }
            HangarTool.HEADS_UP -> { headsSwitch = false; show(Sub.HEADS_UP) }
            HangarTool.SORT_NOTES -> show(Sub.SORT_NOTES)
            HangarTool.TICKET_RAIL -> { TasksOpen.view = TasksView.RAIL; tasksNote = null; go(Spot(Tab.TASKS)) }
            HangarTool.RECEIPT_QUEST -> show(Sub.RECEIPT_QUEST)
            HangarTool.DRINKS -> show(Sub.DRINKS)
            HangarTool.DAY_RECEIPT -> show(Sub.DAY_RECEIPT)
            HangarTool.NIGHT_PAD -> show(Sub.NIGHT_PAD)
            HangarTool.COOL_OFF -> show(Sub.COOL_OFF)
            HangarTool.REFILL -> show(Sub.REFILL)
            HangarTool.ERRAND_RUN, HangarTool.ERRANDS -> show(Sub.ERRANDS)
            HangarTool.INBOX -> show(Sub.INBOX)
            HangarTool.HOME -> show(Sub.CHORES)
            HangarTool.MEALS -> show(Sub.MEALS)
            HangarTool.BRIEF -> show(Sub.BRIEF)
            HangarTool.PROJECTS -> go(Spot(Tab.PROJECTS))
            HangarTool.HABITS -> show(Sub.HABITS)
            HangarTool.PEOPLE -> show(Sub.PEOPLE)
            HangarTool.LEARN -> show(Sub.LEARN)
            HangarTool.JOBS -> show(Sub.JOBS)
            HangarTool.PLAN -> show(Sub.PLAN)
            HangarTool.NOTEBOOK -> show(Sub.NOTEBOOK)
        }
    }

    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { Reminders.scheduleAll(ctx, prefs) }
    LaunchedEffect(Unit) {
        Reminders.scheduleAll(ctx, prefs)
        HeadsAlarms.changed(ctx)
        val report = withContext(Dispatchers.IO) { runCatching { PhoneOutbox.retry(ctx, prefs) }.getOrNull() }
        if (report != null && report.done > 0) snack.showSnackbar(if (report.done == 1) "Saved 1 that was waiting" else "Saved ${report.done} that were waiting")
        if (Build.VERSION.SDK_INT >= 33 && !Reminders.canNotify(ctx) && (prefs.morningOn || prefs.eveningOn || prefs.weeklyOn) && !prefs.askedNotif) {
            prefs.askedNotif = true
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(request) {
        if (wantsAdd(request)) {
            // Opens over whatever is showing.
            hangarOpen = false; adding = true; captureNote = request?.second == NOTE
            onRequestHandled()
        } else request?.let {
            adding = false
            go(placeFor(it))
            hangarOpen = it.second == "hangar"
            headsSwitch = it.second == "heads_switch"
            onRequestHandled()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            prefs.vault = uri
            vault = uri
        }
    }

    // One rule for back: the screen you came from. Screens with steps of their own handle theirs first.
    BackHandler(enabled = trail.canGoBack) { back() }

    LaunchedEffect(vault, tab) {
        val uri = vault ?: return@LaunchedEffect
        if (tab == Tab.VAULT) withContext(Dispatchers.IO) { runCatching { ReadNote.unread(ReadStore(ctx, uri).inbox()).first } }
            .onSuccess { unread = it }
        if (tab == Tab.VAULT) withContext(Dispatchers.IO) { runCatching { Jobs.list(appVault(ctx, uri)).count { !it.closed } } }
            .onSuccess { jobsOpen = it }
    }

    // First run (care-welcome-v1): pick the vault and see what was found before the Deck opens.
    var welcoming by remember { mutableStateOf(vault == null) }
    if (welcoming) { WelcomeScreen(vault, onPick = { picker.launch(null) }, onDone = { welcoming = false }); return }

    val hideNav = (tab == Tab.PROJECTS && here.idea != null) || (tab == Tab.READ && here.article != null) || (tab == Tab.VAULT && vaultEditing)
    Scaffold(
        containerColor = Bg,
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            // One bar (bottom-dock-v1 A): Deck, Tasks, ＋, Vault and Hangar. What needs you is on the Deck.
            androidx.compose.foundation.layout.Column {
            if (!hideNav) FocusBar(hidden = sub == Sub.FOCUS, onOpen = { show(Sub.FOCUS) })
            if (!hideNav) NavBar(if (hangarOpen) null else if (sub == Sub.JOBS || sub == Sub.RECIPES) Tab.VAULT else if (settings || sub != null) null else if (tab == Tab.READ || tab == Tab.PROJECTS) Tab.VAULT else tab,
                hangarOpen = hangarOpen, onHangar = { hangarOpen = true }, onPeek = { peek = true }, onAdd = { adding = true }) {
                if (it == Tab.TASKS && tab != Tab.TASKS) tasksNote = null
                // A tap on the bar starts again from that tab.
                hangarOpen = false; trail = Trail(Spot(it))
            }
            }
        }
    ) { pad ->
        // Consumed so a screen's imePadding() only adds what the keyboard covers beyond the bottom bar.
        Box(Modifier.padding(pad).consumeWindowInsets(pad).fillMaxSize()) {
            if (hideNav) LaunchedEffect(vault, peek) { vault?.let { dueN = dueCount(ctx, it) } }
            when {
                sub == Sub.DID_I -> DidIScreen(vault, prefs, snack) { back() }
                sub == Sub.LAUNCH_PAD -> LaunchPadScreen(vault, prefs, snack, startKit = launchKit) { launchKit = null; back() }
                sub == Sub.NIGHT_PAD -> NightPadScreen(vault, prefs, snack) { back() }
                sub == Sub.COOL_OFF -> CoolOffScreen(vault, snack) { back() }
                sub == Sub.REFILL -> RefillScreen(vault, snack) { back() }
                sub == Sub.ERRAND_RUN -> ErrandRunScreen(vault, snack, onPlaces = { show(Sub.ERRANDS) }) { back() }
                sub == Sub.HEADS_UP -> HeadsUpScreen(vault, prefs, snack, headsSwitch) { headsSwitch = false; back() }
                sub == Sub.TICKET_RAIL -> TicketRailScreen(vault, prefs, snack, TicketInbox.pending, onClearHandled = { TicketInbox.pending = null }) { back() }
                sub == Sub.DAY_RECEIPT -> DayReceiptScreen(vault, prefs, snack) { back() }
                sub == Sub.DRINKS -> DrinksScreen(vault, snack) { back() }
                sub == Sub.RECEIPT_QUEST -> ReceiptQuestScreen(vault, prefs, snack, QuestInbox.pending, onScanHandled = { QuestInbox.pending = null }) { back() }
                sub == Sub.FOCUS -> FocusScreen(
                    vault, prefs, snack, onStart = { t, m -> startFocus(t.text, t.raw.ifEmpty { null }, t.path.ifEmpty { null }, m) },
                    onDeck = { trail = Trail(Spot(Tab.DECK)) }
                ) { back() }
                sub == Sub.FIND -> SearchScreen(vault, snack, onOpen = { show(it) }, onSettings = { go(Spot(trail.here.tab, settings = true)) }, onRead = { go(Spot(Tab.READ)) }) { back() }
                sub == Sub.HABITS -> HabitsScreen(vault, snack) { back() }
                sub == Sub.WEEKLY -> WeeklyScreen(vault, snack, prefs, onMigrate = { show(Sub.MIGRATE) }) { back() }
                sub == Sub.JOBS -> JobsScreen(vault, prefs, snack) { back() }
                sub == Sub.PRINT -> PrintScreen(vault, snack) { back() }
                sub == Sub.MIGRATE -> MigrateScreen(vault, prefs, snack) { back() }
                sub == Sub.SCAN -> ScanScreen(vault, prefs, snack) { back() }
                sub == Sub.SNAP -> SnapScreen(vault, prefs, snack, onScanPage = { trail = trail.swap(Spot(tab, Sub.SCAN)) }) { back() }
                sub == Sub.CHORES -> ChoresScreen(vault, snack) { back() }
                sub == Sub.LEARN -> LearnScreen(vault, prefs, snack) { back() }
                sub == Sub.INBOX -> InboxScreen(vault, prefs, snack) { back() }
                sub == Sub.PEOPLE -> PeopleScreen(vault, snack) { back() }
                sub == Sub.ERRANDS -> ErrandsScreen(vault, snack, onRun = { show(Sub.ERRAND_RUN) }) { back() }
                sub == Sub.MEALS -> MealsScreen(vault, snack) { back() }
                sub == Sub.RECIPES -> RecipesScreen(vault, snack) { back() }
                sub == Sub.TRIAGE -> TriageScreen(vault, prefs, snack) { back() }
                sub == Sub.SORT_NOTES -> SortNotesScreen(vault, snack) { back() }
                sub == Sub.NOTEBOOK -> NotebookScreen(onScan = { show(Sub.SCAN) }) { back() }
                sub == Sub.PLAN -> ShutDownScreen(vault, prefs, snack) { back() }
                sub == Sub.BRIEF -> BriefScreen(vault, prefs, snack) { back() }
                sub == Sub.PLACES -> PlacesScreen(vault, prefs, snack) { back(); deckRev++ }
                sub == Sub.ROUTINE -> RoutineScreen(vault, routineName, snack, onPlan = {
                    // In the morning the Deck does the picking; in the evening it's Shut down.
                    trail = if (DayPlan.isEvening(java.time.LocalDateTime.now())) trail.swap(Spot(tab, Sub.PLAN)) else Trail(Spot(Tab.DECK))
                }) { back() }
                sub == Sub.STUCK -> StuckScreen(vault, snack, prefs, onFocus = { t, m -> startFocus(t.text, t.raw.ifEmpty { null }, t.path.ifEmpty { null }, m) }, onBack = { back() }) { i -> startFocus(i.name, null, null, i.minutes) }
                settings -> SettingsScreen(vault, prefs, startOnBackups = settingsBackups, onPickVault = { picker.launch(null) }, onOpenPlaces = { show(Sub.PLACES) }, onOpenHabits = { show(Sub.HABITS) }, onOpenPrint = { show(Sub.PRINT) })
                tab == Tab.DECK -> DeckScreen(
                    vault, prefs, snack, deckRev, onEditDeck = { show(Sub.PLACES) }, onOpenTool = { openTool(it) }, onOpenTab = { tasksNote = null; go(Spot(it)) }, onOpenSub = { show(it) },
                    onStartFocus = { t, m -> startFocus(t.text, t.raw.ifEmpty { null }, t.path.ifEmpty { null }, m) },
                    onOpenArticle = { go(Spot(Tab.READ, article = it)) }, onPlayRoutine = { routineName = it; show(Sub.ROUTINE) },
                    onFind = { show(Sub.FIND) },
                ) { go(Spot(tab, settings = true)) }
                tab == Tab.CAPTURE -> DeckScreen(
                    vault, prefs, snack, deckRev, onEditDeck = { show(Sub.PLACES) }, onOpenTool = { openTool(it) }, onOpenTab = { tasksNote = null; go(Spot(it)) }, onOpenSub = { show(it) },
                    onStartFocus = { t, m -> startFocus(t.text, t.raw.ifEmpty { null }, t.path.ifEmpty { null }, m) },
                    onOpenArticle = { go(Spot(Tab.READ, article = it)) }, onPlayRoutine = { routineName = it; show(Sub.ROUTINE) },
                    onFind = { show(Sub.FIND) },
                ) { go(Spot(tab, settings = true)) }
                tab == Tab.TASKS -> TasksScreen(
                    vault, prefs, snack, tasksNote, onClearNote = { tasksNote = null },
                    onStartFocus = { t, m -> startFocus(t.text, t.raw, t.path, m) }, onOpenSettings = { go(Spot(tab, settings = true)) },
                    onOpenTriage = { show(Sub.TRIAGE) },
                    onOpenGuardBackups = { settingsBackups = true; go(Spot(tab, settings = true)) },
                    onAddOn = { d -> CapturePreset.date = d; adding = true },
                    onFind = { show(Sub.FIND) },
                )
                tab == Tab.VAULT -> VaultScreen(
                    vault, prefs, snack, unread, jobsOpen, onOpenRead = { go(Spot(Tab.READ)) }, onOpenProjects = { go(Spot(Tab.PROJECTS)) },
                    onOpenJobs = { show(Sub.JOBS) }, onOpenRecipes = { show(Sub.RECIPES) },
                    onOpenTasks = { tasksNote = it; go(Spot(Tab.TASKS)) }, onEditing = { vaultEditing = it },
                    onFind = { show(Sub.FIND) }
                )
                // Projects and Read later have no button on the bar, so they show the way back.
                tab == Tab.PROJECTS -> Column(Modifier.fillMaxSize()) {
                    if (here.idea == null) BackLine(trail.before) { back() }
                    Box(Modifier.weight(1f)) { IdeasScreen(vault, prefs, snack, here.idea) { if (it == null) back() else go(Spot(Tab.PROJECTS, idea = it)) } }
                }
                else -> Column(Modifier.fillMaxSize()) {
                    if (here.article == null) BackLine(trail.before) { back() }
                    Box(Modifier.weight(1f)) { ReadScreen(vault, prefs, snack, here.article) { if (it == null) back() else go(Spot(Tab.READ, article = it)) } }
                }
            }
            // No tab bar here (reader, idea, note edit): a small ✓ pill opens the task peek.
            if (hideNav) TaskPeekPill(dueN, { peek = true }, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp))
        }
        if (peek) TaskPeekSheet(vault, snack, onAll = { tasksNote = null; go(Spot(Tab.TASKS)) }, onDismiss = { peek = false })
        if (adding) AddSheet(
            vault, prefs, snack, scope,
            onSnap = { show(Sub.SNAP) },
            onClose = { adding = false; captureNote = false },
            startNote = captureNote,
        )
        if (editDeck) {
            ModalBottomSheet(onDismissRequest = { editDeck = false; deckRev++ }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Surface2,
                scrimColor = Color.Black.copy(alpha = 0.6f)) {
                CardsScreen(vault, snack, inSheet = true) { editDeck = false; deckRev++ }
            }
        }
        if (hangarOpen) {
            val hangarSheet = rememberModalBottomSheetState()
            // Opens halfway; drag up for the full list. A darker scrim so the screen behind doesn't show through.
            ModalBottomSheet(onDismissRequest = { hangarOpen = false }, sheetState = hangarSheet, containerColor = Surface2,
                scrimColor = Color.Black.copy(alpha = 0.6f)) {
            HangarScreen(vault, prefs, snack, onOpen = { openTool(it) }, needs = dockDots,
                onOpenKit = { openTool(HangarTool.LAUNCH_PAD); launchKit = it ?: NEW_KIT },
                onEdit = { hangarOpen = false; show(Sub.PLACES) })
            }
        }
    }
}

/** "‹ Tasks": where back goes from Projects and Read later. */
@Composable
private fun BackLine(to: Spot?, onBack: () -> Unit) {
    if (to == null) return
    Text("‹ " + if (to.sub == null && !to.settings) to.tab.label else "Back", color = Muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clickable(onClick = onBack).padding(start = 18.dp, top = 10.dp, end = 18.dp))
}
