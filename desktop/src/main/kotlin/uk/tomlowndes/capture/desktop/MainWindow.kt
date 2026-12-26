package uk.tomlowndes.capture.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.tomlowndes.capture.DeckConfig
import uk.tomlowndes.capture.HomeCard
import uk.tomlowndes.capture.ReadNote
import uk.tomlowndes.capture.Tags
import java.io.File
import java.time.LocalDate
import javax.swing.JFileChooser
import javax.swing.UIManager

@Composable
fun MainWindow(state: AppState) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Bg)) {
    val narrow = maxWidth < NARROW_BELOW_DP.dp
    CompositionLocalProvider(LocalWinWidth provides maxWidth) {
    LaunchedEffect(narrow, state.tab, state.hangarTool) { state.railOpen = false }
    Row(Modifier.fillMaxSize().background(Bg)) {
        if (narrow) Rail(state) else Sidebar(state)
        Box(Modifier.fillMaxHeight().width(1.dp).background(Divider))
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (state.vault == null && state.tab != Tab.SETTINGS) Welcome(state)
            else when (state.tab) {
                Tab.DECK -> DeckPane(state)
                Tab.HANGAR -> HangarPane(state)
                Tab.SORT_NOTES -> SortNotesPane(state)
                // Tasks has the phone's four views (rail-in-tasks-v2): Today · Rail · Later · Chores.
                in TASK_VIEWS -> Column(Modifier.fillMaxSize()) {
                    Pill(listOf("Today", "Rail", "Later", "Chores"), TASK_VIEWS.indexOf(state.tab), Modifier.padding(start = 28.dp, top = 14.dp).width(420.dp)) {
                        state.tab = TASK_VIEWS[it]
                    }
                    Box(Modifier.weight(1f)) {
                        when (state.tab) {
                            Tab.RAIL -> RailPane(state)
                            Tab.CHORES -> HomePane(state)
                            else -> TasksPane(state, upcoming = state.tab == Tab.UPCOMING)
                        }
                    }
                }
                // Projects, Read later, Inbox, Home and People are chips along the top of Vault.
                Tab.VAULT, Tab.PROJECTS, Tab.READ, Tab.INBOX, Tab.HOME, Tab.PEOPLE, Tab.FIND -> Column(Modifier.fillMaxSize()) {
                    VaultChips(state)
                    Box(Modifier.weight(1f)) {
                        when (state.tab) {
                            Tab.PROJECTS -> ProjectsPane(state)
                            Tab.READ -> ReadPane(state)
                            Tab.FIND -> FindPane(state)
                            Tab.HOME -> HomePane(state)
                            Tab.INBOX -> InboxPane(state)
                            Tab.PEOPLE -> PeoplePane(state)
                            else -> VaultPane(state)
                        }
                    }
                }
                Tab.SETTINGS -> SettingsPane(state)
                Tab.WEEKLY -> WeeklyPane(state)
                Tab.ROUTINES -> RoutinesPane(state)
                Tab.JOBS -> JobsPane(state)
                Tab.JARVIS -> { state.quickVisible = true; DeckPane(state) }
                else -> Unit
            }
            SnackbarHost(state.snack, Modifier.align(Alignment.BottomEnd).padding(24.dp).widthIn(max = 460.dp)) { data ->
                Snackbar(data, containerColor = SnackBg, contentColor = SnackText,
                    actionColor = SnackAction, shape = RoundedCornerShape(12.dp))
            }
        }
    }
    // Narrow mode: the full sidebar over the page, with a dim backdrop that closes it.
    if (narrow && state.railOpen) Row(Modifier.fillMaxSize()) {
        Sidebar(state)
        Box(Modifier.weight(1f).fillMaxHeight().background(Color(0x99000000)).clickable { state.railOpen = false })
    }
    }
    }
    if (state.slipOpen) DailySlipDialog(state) { state.slipOpen = false }
    state.printSummaryOf?.let { src -> PrintSummaryDialog(state, src) { state.printSummaryOf = null } }
    // The focus timer from Deck: a tray notification when it runs out, whichever tab is open.
    LaunchedEffect(state.focus) {
        val f = state.focus ?: return@LaunchedEffect
        if (f.pausedLeft != null || f.asking) return@LaunchedEffect
        delay(f.left())
        state.notify("Focus time's up", f.task.text)
    }
    // Sidebar counts, refreshed whenever notes may have changed.
    LaunchedEffect(state.vault, state.changes) {
        val today = LocalDate.now()
        state.io("Couldn't read the vault") {
            val tasks = state.writer()?.listTasks().orEmpty()
            Triple(
                tasks.count { t -> t.due?.isBefore(today) == true } to Tags.filterCounts(tasks, 6),
                state.ideaStore()?.list()?.count { it.status.lowercase() == "active" } ?: 0,
                state.readStore()?.inbox()?.let { ReadNote.unread(it).first } ?: 0
            )
        }?.let { (o, i, u) -> state.overdue = o.first; state.tagCounts = o.second; state.activeProjects = i; state.unread = u }
        state.vault?.let { v -> state.hangar = state.io("Couldn't read Hangar") { loadDeskHangar(state, v) } }
    }
}

@Composable
private fun Sidebar(state: AppState) {
    Column(Modifier.width(220.dp).fillMaxHeight().background(SideBg).padding(horizontal = 12.dp, vertical = 18.dp)) {
        Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 14.dp)) {
            Text("Flight Deck", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextMain)
            Text("v${DesktopUpdate.installed}", fontSize = 12.sp, color = Faint)
        }
        Row(
            Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(12.dp)).background(Surface1)
                .border(1.dp, Outline, RoundedCornerShape(12.dp)).hand().clickable { state.tab = Tab.FIND }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.Search, null, tint = Muted, modifier = Modifier.size(16.dp).padding(end = 8.dp))
            Text("Search…", fontSize = 13.sp, color = Muted, modifier = Modifier.weight(1f))
            Text("Ctrl K", fontSize = 11.sp, color = Faint, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
        }
        Row(
            Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(12.dp)).background(AmberTint)
                .hand().clickable { state.quickVisible = true }.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.Add, null, tint = Amber, modifier = Modifier.size(16.dp).padding(end = 8.dp))
            Text("Quick capture", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Amber, modifier = Modifier.weight(1f))
            Text("Ctrl N", fontSize = 11.sp, color = Faint, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
        }
        NavItem(state, Tab.DECK, Icons.Outlined.Home, "Deck")
        NavItem(state, Tab.TASKS, Icons.Outlined.Check, "Tasks", also = TASK_VIEWS.toSet())
        NavItem(state, Tab.VAULT, Icons.Outlined.Inventory2, "Vault", also = VAULT_ALSO)
        NavItem(state, Tab.HANGAR, Icons.Outlined.GridView, "Hangar")
        state.routine?.let { r ->
            NavItem(state, Tab.ROUTINES, Icons.Outlined.Check, r.routine.name) { Text("${r.step + 1}/${r.routine.steps.size}", fontSize = 12.sp, color = Faint, fontWeight = FontWeight.SemiBold) }
        }
        Spacer(Modifier.weight(1f))
        HeadlessSync.sidebarLine()?.let { (line, good) ->
            Text(line, fontSize = 12.sp, color = if (good) TaskGreen else Amber, modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        NavItem(state, Tab.SETTINGS, Icons.Outlined.Settings, "Settings") { if (DesktopUpdate.waiting()) Box(Modifier.size(8.dp).clip(CircleShape).background(Primary)) }
        var showTip by remember { mutableStateOf(state.prefs.captureTip) }
        if (showTip || state.hotkeyFailed) Column(
            Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, Outline, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Quick capture from any app:", fontSize = 12.sp, color = Muted, modifier = Modifier.weight(1f))
                if (!state.hotkeyFailed) Text("×", fontSize = 14.sp, color = Muted, modifier = Modifier.clip(CircleShape).hand().clickable {
                    showTip = false; state.prefs.captureTip = false
                }.padding(horizontal = 12.dp, vertical = 8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { state.hotkeyLabel.split(" + ").forEach { Kbd(it) } }
            Text(
                if (state.hotkeyFailed) "Another app is using this shortcut. Pick another in Settings."
                else "Closing the window keeps it in the tray.",
                fontSize = 12.sp, color = if (state.hotkeyFailed) Warn else Muted, lineHeight = 16.sp
            )
        }
    }
}

/** Narrow mode's sidebar: icons only (windows-narrow-v1). ☰ pops the full sidebar open. */
@Composable
private fun Rail(state: AppState) {
    @Composable
    fun RailIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, dot: Boolean = false, onClick: () -> Unit) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(if (on) PrimaryTint else Color.Transparent).hand().clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = if (on) Primary else Muted, modifier = Modifier.size(18.dp))
            if (dot) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(7.dp).clip(CircleShape).background(TaskGreen))
        }
    }
    Column(
        Modifier.width(NARROW_RAIL_WIDTH).fillMaxHeight().background(SideBg).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        RailIcon(Icons.Outlined.Menu, state.railOpen) { state.railOpen = !state.railOpen }
        RailIcon(Icons.Outlined.Home, state.tab == Tab.DECK) { state.tab = Tab.DECK }
        RailIcon(Icons.Outlined.Add, false) { state.quickVisible = true }
        RailIcon(Icons.Outlined.Check, state.tab in TASK_VIEWS) { state.taskNote = null; state.tab = Tab.TASKS }
        RailIcon(Icons.Outlined.Inventory2, state.tab in VAULT_ALSO) { state.tab = Tab.VAULT }
        RailIcon(Icons.Outlined.GridView, state.tab == Tab.HANGAR) { state.hangarTool = null; state.tab = Tab.HANGAR }
        Spacer(Modifier.weight(1f))
        RailIcon(Icons.Outlined.Settings, state.tab == Tab.SETTINGS, dot = DesktopUpdate.waiting()) { state.tab = Tab.SETTINGS }
    }
}

@Composable
private fun NavItem(state: AppState, tab: Tab, icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, also: Set<Tab> = emptySet(), trailing: @Composable () -> Unit = {}) {
    val on = state.tab == tab || state.tab in also
    Row(
        Modifier.fillMaxWidth().padding(bottom = 2.dp).clip(RoundedCornerShape(12.dp)).background(if (on) PrimaryTint else Color.Transparent)
            .hand().clickable { if (tab == Tab.TASKS && state.tab != Tab.TASKS) state.taskNote = null; state.tab = tab }.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, name, tint = if (on) Primary else Muted, modifier = Modifier.size(18.dp))
        Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (on) Primary else Muted, modifier = Modifier.weight(1f))
        trailing()
    }
}

/** The views along the top of Tasks, in order. */
internal val TASK_VIEWS = listOf(Tab.TASKS, Tab.RAIL, Tab.UPCOMING, Tab.CHORES)

/** Vault's chips. Inbox, Home and People open from Hangar, the same as on the phone, so they are not chips here. */
private val VAULT_CHIPS = listOf(Tab.VAULT to "Notes", Tab.PROJECTS to "💡 Projects", Tab.READ to "📖 Read later")
private val VAULT_ALSO = VAULT_CHIPS.map { it.first }.toSet() + setOf(Tab.FIND, Tab.INBOX, Tab.HOME, Tab.PEOPLE)

@Composable
private fun VaultChips(state: AppState) {
    // Inbox and Home only show while their Deck cards are on (or you're on that page).
    var hidden by remember { mutableStateOf<Set<HomeCard>>(emptySet()) }
    LaunchedEffect(state.vault) { hidden = withContext(Dispatchers.IO) { state.vault?.let { v -> runCatching { DeckConfig.load(v).hidden }.getOrNull() } ?: emptySet() } }
    Row(Modifier.padding(start = 28.dp, end = 28.dp, top = 14.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        VAULT_CHIPS.forEach { (tab, label) ->
            val show = when (tab) { Tab.INBOX -> HomeCard.INBOX !in hidden; Tab.HOME -> HomeCard.CHORES !in hidden; else -> true } || state.tab == tab
            if (show) {
                val n = when (tab) { Tab.PROJECTS -> state.activeProjects; Tab.READ -> state.unread; Tab.INBOX -> state.inboxOpen; else -> 0 }
                Chip(if (n > 0) "$label · $n" else label, selected = state.tab == tab || (tab == Tab.VAULT && state.tab == Tab.FIND), small = true) { state.tab = tab }
            }
        }
    }
}

@Composable
private fun Welcome(state: AppState) {
    Column(Modifier.fillMaxSize().padding(60.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        H1("Pick your vault")
        Sub("The folder that holds your Obsidian vault (the one with .obsidian in it). Notes are read and written there directly.",
            Modifier.padding(top = 8.dp, bottom = 20.dp).widthIn(max = 460.dp))
        PrimaryButton("Choose folder…") { pickVault(state) }
    }
}

/** Folder picker; checks it looks like a vault. */
fun pickVault(state: AppState) {
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    val chooser = JFileChooser(state.prefs.vault ?: File(System.getProperty("user.home"))).apply {
        dialogTitle = "Choose your Obsidian vault folder"
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
    }
    if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return
    val dir = chooser.selectedFile ?: return
    state.setVault(dir)
    if (!File(dir, ".obsidian").isDirectory) state.say("No .obsidian folder in ${dir.name}. Is this the vault's top folder?")
}
