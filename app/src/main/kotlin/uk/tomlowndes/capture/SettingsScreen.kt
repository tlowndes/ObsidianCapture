package uk.tomlowndes.capture

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SettingRow(title: String, sub: String? = null, trailing: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = TextBody)
            if (sub != null) Text(sub, fontSize = TextCaption, color = Muted)
        }
        trailing()
    }
}

@Composable
internal fun AppSwitch(checked: Boolean, onChange: (Boolean) -> Unit) = Switch(
    checked, onChange,
    colors = SwitchDefaults.colors(
        checkedTrackColor = Primary, checkedThumbColor = Color.White,
        uncheckedTrackColor = Outline, uncheckedThumbColor = Muted, uncheckedBorderColor = Outline
    )
)

@Composable
internal fun PathField(label: String, value: String, onChange: (String) -> Unit) {
    var v by remember(value) { mutableStateOf(value) }
    OutlinedTextField(
        v, { v = it; onChange(it) }, label = { Text(label) }, singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), colors = fieldColors()
    )
}

/** One line of Settings: a name, what it's set to now, and a chevron. */
@Composable
private fun SettingsLink(title: String, now: String, nowColour: Color? = null, onClick: () -> Unit) =
    RowSurface(title, now, subColour = nowColour ?: Muted, onClick = onClick, trailing = { Text("›", fontSize = TextTitle, color = Muted) })

@Composable
fun SettingsScreen(vault: Uri?, prefs: AppPrefs, startOnBackups: Boolean = false, onPickVault: () -> Unit, onOpenPlaces: () -> Unit = {}, onOpenPrint: () -> Unit = {}) {
    val ctx = LocalContext.current
    var notesOpen by remember { mutableStateOf(false) }
    var cardsOn by remember { mutableStateOf<DeckLayout?>(null) }
    val secrets = remember { SecretStore(ctx) }
    var ghMasked by remember { mutableStateOf(secrets.githubToken?.let { "••••" + it.takeLast(4) }) }
    var editingGh by remember { mutableStateOf(false) }
    var jvMasked by remember { mutableStateOf(secrets.jarvisToken?.let { "••••" + it.takeLast(4) }) }
    var editingJv by remember { mutableStateOf(false) }
    var jvSpeak by remember { mutableStateOf(prefs.jarvisSpeak) }
    var jvPing by remember { mutableStateOf<Jarvis.Ping?>(null) }
    var jvTesting by remember { mutableStateOf(false) }
    var jvVoiceLabel by remember { mutableStateOf(prefs.jarvisVoiceLabel) }
    var jvPickVoice by remember { mutableStateOf(false) }
    var jvSpeed by remember { mutableStateOf(prefs.jarvisSpeed) }
    var ckMasked by remember { mutableStateOf(secrets.claudeKey?.let { "••••" + it.takeLast(4) }) }
    var editingCk by remember { mutableStateOf(false) }
    var brainOn by remember { mutableStateOf(prefs.phoneBrain) }
    var clever by remember { mutableStateOf(prefs.brainClever) }
    var phSpeech by remember { mutableStateOf(prefs.phoneSpeech) }
    var nanoOn by remember { mutableStateOf(prefs.nanoBrain) }
    var nanoToBox by remember { mutableStateOf(prefs.nanoToBox) }
    var nanoState by remember { mutableStateOf(PhoneNano.state) }
    LaunchedEffect(nanoOn) { if (nanoOn) nanoState = withContext(Dispatchers.IO) { PhoneNano.ensure() } }
    var phVoice by remember { mutableStateOf(prefs.phoneVoice) }
    if (jvPickVoice) JarvisVoiceSheet(prefs, onPick = { id, label ->
        prefs.jarvisVoice = id; prefs.jarvisVoiceLabel = label; jvVoiceLabel = label; jvPickVoice = false
    }) { jvPickVoice = false }
    var checks by remember { mutableStateOf(prefs.updateChecks) }
    val installed = remember { AppUpdate.installed(ctx) }
    val scope = rememberCoroutineScope()
    if (editingGh) {
        var draft by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { editingGh = false }, containerColor = Surface1,
            title = { Text("GitHub token") },
            text = {
                OutlinedTextField(draft, { draft = it }, singleLine = true, colors = fieldColors(),
                    visualTransformation = PasswordVisualTransformation(), placeholder = { Text("github_pat_…") })
            },
            confirmButton = {
                TextButton(onClick = {
                    secrets.githubToken = draft
                    ghMasked = secrets.githubToken?.let { "••••" + it.takeLast(4) }
                    editingGh = false
                }, enabled = draft.isNotBlank()) { Text("Save", color = Primary) }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (ghMasked != null) { secrets.githubToken = null; ghMasked = null }
                    editingGh = false
                }) { Text(if (ghMasked != null) "Remove" else "Cancel", color = Muted) }
            }
        )
    }
    if (editingCk) {
        var draft by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { editingCk = false }, containerColor = Surface1,
            title = { Text("Claude key") },
            text = {
                Column {
                    OutlinedTextField(draft, { draft = it }, singleLine = true, colors = fieldColors(),
                        visualTransformation = PasswordVisualTransformation(), placeholder = { Text("sk-ant-…") })
                    Text("From console.anthropic.com › API keys. Kept encrypted on this phone only.", fontSize = TextCaption, color = Muted,
                        modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    secrets.claudeKey = draft
                    ckMasked = secrets.claudeKey?.let { "••••" + it.takeLast(4) }
                    editingCk = false
                }, enabled = draft.isNotBlank()) { Text("Save", color = Primary) }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (ckMasked != null) { secrets.claudeKey = null; ckMasked = null }
                    editingCk = false
                }) { Text(if (ckMasked != null) "Remove" else "Cancel", color = Muted) }
            }
        )
    }
    if (editingJv) {
        var draft by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { editingJv = false }, containerColor = Surface1,
            title = { Text("Server token") },
            text = {
                OutlinedTextField(draft, { draft = it }, singleLine = true, colors = fieldColors(),
                    visualTransformation = PasswordVisualTransformation(), placeholder = { Text("Bearer token from the Oracle box") })
            },
            confirmButton = {
                TextButton(onClick = {
                    secrets.jarvisToken = draft
                    jvMasked = secrets.jarvisToken?.let { "••••" + it.takeLast(4) }
                    editingJv = false; jvPing = null
                }, enabled = draft.isNotBlank()) { Text("Save", color = Primary) }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (jvMasked != null) { secrets.jarvisToken = null; jvMasked = null }
                    editingJv = false
                }) { Text(if (jvMasked != null) "Remove" else "Cancel", color = Muted) }
            }
        )
    }
    LaunchedEffect(vault) {
        val uri = vault ?: return@LaunchedEffect
        cardsOn = runCatching { VaultMirror.load(ctx, uri, { cardsOn = it }) { v -> DeckConfig.load(v) } }.getOrNull()
    }

    val guardSnack = remember { SnackbarHostState() }
    var page by remember { mutableStateOf(if (startOnBackups) SettingsPage.BACKUPS else SettingsPage.MAIN) }
        val back = { page = if (page == SettingsPage.SWIPES) SettingsPage.TASKS else SettingsPage.MAIN }
    BackHandler(enabled = page != SettingsPage.MAIN) { back() }

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp).verticalScroll(rememberScrollState())) {
        when (page) {
        // Settings tidy-v1: one short main page, the technical bits on their own pages.
        SettingsPage.MAIN -> {
        // polish-search-settings-v1: three groups. Tasks settings share a page; everything else is one tap from here.
        Box(Modifier.height(8.dp))
        ScreenTitle("Settings")
        val vaultName = vault?.let { Uri.decode(it.lastPathSegment ?: it.toString()).substringAfterLast(':').substringAfterLast('/') }
        var places by remember { mutableStateOf<PlaceState?>(null) }
        LaunchedEffect(vault) {
            val uri = vault ?: return@LaunchedEffect
            places = withContext(Dispatchers.IO) { runCatching { PhonePlaces.load(ctx, uri, prefs) }.getOrNull() }
        }
        SectionLabel("Display and vault")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsLink("Text size", DisplayText.CHOICES.firstOrNull { it.second == DisplayText.scale }?.first ?: "Normal") { page = SettingsPage.DISPLAY }
            SettingsLink("Vault", vaultName ?: "Not picked yet. Tap to choose it.", if (vault == null) Amber else null, onClick = onPickVault)
            SettingsLink("Folders", "Projects, images, the notes the app uses") { page = SettingsPage.VAULT }
            SettingsLink("Reminders", "What the app nudges you about") { page = SettingsPage.REMINDERS }
        }

        SectionLabel("What's on screen")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val onDeck = places?.let { p -> Element.values().filter { p.place(it) == Lives.BOTH || p.place(it) == Lives.MAIN }.sortedBy { e -> listOf(Element.RAIL, Element.PRINT, Element.NEXT_STEP).indexOf(e).let { i -> if (i < 0) 9 else i } }.map { it.label } }
            SettingsLink("Deck", onDeck?.let { l -> l.take(3).joinToString(", ") + if (l.size > 3) " and ${l.size - 3} more" else "" } ?: "Cards and tools", onClick = onOpenPlaces)
            val tools = places?.let { p -> Element.values().filter { it.hangarOk && it != Element.PLAN }.partition { p.on(it) } }
            SettingsLink("Hangar", tools?.let { (on, off) -> "${on.size} tools" + if (off.isEmpty()) "" else ", ${off.size} off" } ?: "Tools", onClick = onOpenPlaces)
            SettingsLink("Tasks", "Swipes, steps and your usual day") { page = SettingsPage.TASKS }
            // Fold the extra doors (fold-doors-v1): put the folded widgets back in the picker.
            var allW by remember { mutableStateOf(prefs.allWidgets) }
            RowSurface("Show every widget", "Ones on your home screen always stay", trailing = {
                AppSwitch(allW) { allW = it; prefs.allWidgets = it; Thread { WidgetFold.apply(ctx.applicationContext, prefs) }.start() }
            })
        }

        SectionLabel("Account and help")
        var wlSetup by remember { mutableStateOf(false) }
        val wlSaved = remember(wlSetup) { SecretStore(ctx).worklogClient() != null }
        val latest = AppUpdate.release?.version ?: prefs.updateLatest?.removePrefix("v")
        val newer = latest != null && Updater.isNewer(latest, installed)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsLink("Printer", SlipPrinter.saved(ctx)?.name ?: "Not paired", onClick = onOpenPrint)
            SettingsLink("Calendars", "Which ones show in the app") { page = SettingsPage.CALENDARS }
            SettingsLink("Worklog", if (wlSaved) "Connected" else "Not set up") { wlSetup = true }
            SettingsLink("Claude", if (brainOn && ckMasked != null) "On this phone" else "Off") { page = SettingsPage.JARVIS }
            SettingsLink("Server", "Oracle, Tailscale and sync fallback") { page = SettingsPage.ADVANCED }
            SettingsLink("Quick Task backups", if (prefs.quickGuard) "Watching for odd changes" else "Off") { page = SettingsPage.BACKUPS }
            SettingsLink("About and updates", if (newer) "$latest is ready to install" else "Version $installed", if (newer) Green else null) { page = SettingsPage.UPDATES }
        }
        // Optional systems only while their cards are on (care-welcome-v1).
        cardsOn?.let { l -> if (HomeCard.HABITS !in l.hidden) HealthSettings(prefs, vault) }
        if (wlSetup) WorklogSetupDialog(onDismiss = { wlSetup = false }, onChanged = { })
        Box(Modifier.height(20.dp))
        }

        SettingsPage.TASKS -> {
            SubPageTitle("Tasks", back)
            var inline by remember { mutableStateOf(prefs.subtasksInline) }
            // Energy reshuffle (energy-reshuffle-v1): what 100% means.
            var usual by remember { mutableStateOf(prefs.reshuffleUsual) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsLink("Swipe on tasks", if (prefs.taskSwipe) "Right ${prefs.swipeRight.short.lowercase()}, left ${prefs.swipeLeft.short.lowercase()}" else "Off") { page = SettingsPage.SWIPES }
                RowSurface("Subtasks open", trailing = {
                    Segmented(listOf("Under task", "Sheet"), if (inline) 0 else 1) { inline = it == 0; prefs.subtasksInline = inline }
                })
                RowSurface("Usual day", "Actions that fit at 100% on ⚡ Reshuffle", trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("−", fontSize = TextTitle, color = if (usual > 1) Primary else Outline,
                            modifier = Modifier.clip(CircleShape).clickable(enabled = usual > 1) { usual -= 1; prefs.reshuffleUsual = usual }.padding(horizontal = 14.dp, vertical = 8.dp))
                        Text("$usual", fontSize = TextBody, fontWeight = FontWeight.Bold)
                        Text("+", fontSize = TextTitle, color = if (usual < 30) Primary else Outline,
                            modifier = Modifier.clip(CircleShape).clickable(enabled = usual < 30) { usual += 1; prefs.reshuffleUsual = usual }.padding(horizontal = 14.dp, vertical = 8.dp))
                    }
                })
            }
        }

        SettingsPage.BACKUPS -> {
            SubPageTitle("Quick Task backups", back)
            QuickBackupsSection(vault, prefs) { msg -> scope.launch { guardSnack.showSnackbar(msg) } }
            SnackbarHost(guardSnack)
        }
        SettingsPage.DISPLAY -> {
            SubPageTitle("Text size", back)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                DisplayText.CHOICES.forEach { (label, v) -> AppChip(DisplayText.scale == v, { DisplayText.save(ctx, v) }, { Text(label) }) }
            }
            Text("Scales the text everywhere in the app. Taps and layouts stay as they are.", fontSize = TextCaption, color = Muted, modifier = Modifier.padding(top = 10.dp))
        }
        SettingsPage.SWIPES -> {
            SubPageTitle("Swipes", back)
            SwipesSection(prefs)
        }
        SettingsPage.REMINDERS -> {
            SubPageTitle("Reminders", back)
            RemindersSection(prefs)
        }
        SettingsPage.CALENDARS -> {
            SubPageTitle("Calendars", back)
            CalendarSection(vault)
        }
        SettingsPage.JARVIS -> {
            SubPageTitle("Claude", back)
        GroupLabel("Claude from the phone")
        SettingRow("Use Claude", if (ckMasked == null) "Off until you add a key and turn this on. It costs money."
            else "Chat, sorting, research, steps and summaries. Off until you turn it on. It costs money.") {
            AppSwitch(brainOn && ckMasked != null) { brainOn = it; prefs.phoneBrain = it; if (it && ckMasked == null) editingCk = true }
        }
        SettingRow("Claude key", ckMasked?.let { "$it · kept in secure storage" } ?: "Not set") {
            TextButton(onClick = { editingCk = true }) { Text(if (ckMasked == null) "Add" else "Change", color = Primary) }
        }
        Text("Model", fontSize = TextBody, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
        PillSwitch(listOf("Fast", "Clever"), if (clever) 1 else 0) { clever = it == 1; prefs.brainClever = clever }
        Text(if (clever) "Clever is for everyday chat. Sorting, research, steps and summaries stay on Fast." else "Fast is the usual model. A quiet month stays very cheap.",
            fontSize = TextCaption, color = Muted, modifier = Modifier.padding(top = 6.dp))
        SettingRow("On this phone", "Worked out from what Claude reports") {
            Text(prefs.brainSpend.label(), fontSize = TextSmall, color = Muted)
        }
        CapSettings(prefs, vault)
        Text("Used for the Daily Brief, print summaries and similar jobs. Capture itself is Task, Read later and Note.",
            fontSize = TextCaption, color = Muted, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
        }
        SettingsPage.UPDATES -> {
            SubPageTitle("About and updates", back)
        SettingRow("Check for updates on launch") { AppSwitch(checks) { checks = it; prefs.updateChecks = it } }
        SettingRow("GitHub token", ghMasked ?: "Not set") {
            TextButton(onClick = { editingGh = true }) { Text(if (ghMasked == null) "Add" else "Change", color = Primary) }
        }
        Text(
            "Read-only: ObsidianCapture repo only, Contents read.",
            fontSize = TextCaption, color = Muted, modifier = Modifier.padding(bottom = 4.dp)
        )
        TextButton(onClick = {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/settings/personal-access-tokens/new"))) }
        }) { Text("Open GitHub", color = Primary) }
        SettingRow("Installed") { Text(installed, color = Muted, modifier = Modifier.padding(end = 12.dp)) }
        SettingRow("Latest") {
            val rel = AppUpdate.release
            val latest = rel?.version ?: prefs.updateLatest?.removePrefix("v")
            val newer = latest != null && Updater.isNewer(latest, installed)
            Text(
                when {
                    AppUpdate.phase == AppUpdate.Phase.CHECKING -> "Checking…"
                    latest == null -> "—"
                    newer -> "$latest available"
                    else -> "$latest · up to date"
                },
                color = if (newer) Green else Muted, modifier = Modifier.padding(end = 12.dp)
            )
        }
        SettingRow("Last checked") { Text(checkedAgo(prefs.updateCheckedAt), color = Muted, modifier = Modifier.padding(end = 12.dp)) }
        AppUpdate.error?.let { Text(it, fontSize = TextCaption, color = Amber, modifier = Modifier.padding(bottom = 4.dp)) }
        TextButton(onClick = {
            scope.launch {
                AppUpdate.check(ctx, force = true)
                if (AppUpdate.phase == AppUpdate.Phase.AVAILABLE) prefs.updateSkip = null
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Check now", color = Primary) }

        }
        SettingsPage.ADVANCED -> {
            SubPageTitle("Server", back)
        var fallbackOn by remember { mutableStateOf(prefs.serverFallback) }
        var staleMin by remember { mutableStateOf(prefs.fallbackStaleMin) }
        var checking by remember { mutableStateOf(false) }
        GroupLabel("Sync fallback")
        SettingRow("Server fallback", "Off unless you turn it on. Then a phone that has not synced for a while reads and saves through the server's copy.") {
            AppSwitch(fallbackOn) { on ->
                fallbackOn = on; prefs.serverFallback = on
                vault?.let { uri -> scope.launch { withContext(Dispatchers.IO) { VaultRoute.check(ctx, uri, force = true) } } }
            }
        }
        if (fallbackOn) {
            SettingRow("Counts as stale after", "Server copy newer than the phone's by this much") {
                TextButton(onClick = {
                    staleMin = STALE_STEPS.getOrNull(STALE_STEPS.indexOf(staleMin) + 1) ?: STALE_STEPS[0]
                    prefs.fallbackStaleMin = staleMin
                }) { Text("$staleMin min ▾", color = Muted, fontSize = TextSmall) }
            }
            val rs = VaultRoute.state
            val hm = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
            fun clock(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).format(hm)
            val lastSub = when {
                rs.error != null -> "Can't reach the server: ${rs.error}"
                rs.checkedAt == 0L -> "Not checked yet"
                rs.serverAt == 0L -> "Checked ${clock(rs.checkedAt)}"
                else -> "Phone " + (rs.phoneAt?.let { clock(it) } ?: "missing") + " · Server ${clock(rs.serverAt)}" +
                    if (rs.useServer) " · using server" else ""
            }
            SettingRow("Last check", lastSub) {
                TextButton(enabled = vault != null && !checking, onClick = {
                    val uri = vault ?: return@TextButton
                    checking = true
                    scope.launch { withContext(Dispatchers.IO) { VaultRoute.check(ctx, uri, force = true) }; checking = false }
                }) { Text(if (checking) "Checking…" else "Check now", color = Primary) }
            }
            Text("Uses the server address and token above.", fontSize = TextCaption, color = Muted,
                modifier = Modifier.padding(bottom = 6.dp))
        }
        }
        SettingsPage.VAULT -> {
            SubPageTitle("Folders", back)
        SettingRow("Vault folder", vault?.let { Uri.decode(it.lastPathSegment ?: it.toString()) } ?: "Not selected") {
            TextButton(onClick = onPickVault) { Text(if (vault == null) "Choose" else "Change", color = Primary) }
        }
        SettingRow("Notes used") { TextButton(onClick = { notesOpen = !notesOpen }) { Text(if (notesOpen) "⌄" else "›", color = Muted) } }
        if (notesOpen) {
            PathField("Projects folder", prefs.ideasDir) { prefs.ideasDir = it }
            PathField("Images folder", prefs.imagesDir) { prefs.imagesDir = it }
            listOf(VaultTasks.QUICK_TASK, Jobs.DIR, FlightNotes.STUCK, FlightNotes.FOCUS_LOG, Habits.PATH, DeckConfig.PATH).forEach {
                Text(it, fontSize = TextCaption, color = Muted, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
        }
        }
        Text("", Modifier.padding(bottom = 16.dp))
    }
}

private enum class SettingsPage { MAIN, TASKS, DISPLAY, BACKUPS, SWIPES, REMINDERS, CALENDARS, JARVIS, UPDATES, VAULT, ADVANCED }
