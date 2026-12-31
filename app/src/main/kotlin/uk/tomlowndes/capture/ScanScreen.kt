package uk.tomlowndes.capture

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Where scanned notebook pages are kept (paper-planner-v1). */
private const val SCANS = "${MetaPaths.HOME}/Scans"
private val HM = DateTimeFormatter.ofPattern("HH:mm")
private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)

/** Reads the text on a photo, on the phone (ML Kit, no upload). Used only when there's no Claude key. */
private suspend fun readPage(ctx: Context, photo: Uri): String = suspendCancellableCoroutine { cont ->
    val recogniser = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    val image = runCatching { InputImage.fromFilePath(ctx, photo) }.getOrElse { cont.resumeWithException(it); return@suspendCancellableCoroutine }
    recogniser.process(image)
        .addOnSuccessListener { text ->
            val lines = text.textBlocks.flatMap { it.lines }.sortedBy { it.boundingBox?.top ?: 0 }.joinToString("\n") { it.text }
            recogniser.close()
            cont.resume(lines)
        }
        .addOnFailureListener { recogniser.close(); cont.resumeWithException(it) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** What's in the vault now, to spot lines already added and the task a × ticks off. */
private class VaultNow(val open: List<TaskItem>, val taskTexts: Set<String>, val events: List<AppEvent>, val inbox: String)

private fun vaultNow(ctx: Context, uri: Uri): VaultNow {
    val lists = VaultWriter(ctx, uri).listTaskLists()
    val v = appVault(ctx, uri)
    return VaultNow(
        lists.open, (lists.open.map { it.text } + lists.done.map { it.text }).toSet(),
        runCatching { AppEvents.load(v) }.getOrDefault(emptyList()),
        runCatching { VaultIo.read(v, VaultWriter.INBOX + "/" + VaultWriter.INBOX_NOTE) }.getOrDefault(""),
    )
}

/** One card on the Review screen: the line, whether it's already in the vault, and (for ×) the task it ticks. */
private class ScanRow(val line: ScanLine, val already: Boolean, val match: TaskItem?) {
    val saves get() = !already && (line.kind != ScanKind.DONE || match != null)
}

/**
 * Scan a notebook page (paper-planner-v1): Google's page finder takes the photo, Claude reads the handwriting and the
 * date box, and every line lands on a Review screen. Nothing is saved until Add all: • tasks and ★ ideas go to Quick Task
 * dated to the page, ○ events to Events.md (and Proton, if that's on), – notes to the inbox under a 📓 line that links
 * the photo, and a × ticks off the task it names. Lines already in the vault are skipped. Without a Claude key the
 * page is read on the phone instead (rougher with handwriting).
 */
@Composable
fun ScanScreen(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val key = remember { SecretStore(ctx).claudeKey?.takeIf { it.isNotBlank() } }
    var photo by remember { mutableStateOf<Uri?>(null) }
    var jpeg by remember { mutableStateOf<ByteArray?>(null) }
    var reading by remember { mutableStateOf(false) }
    var read by remember { mutableStateOf(false) }
    val lines = remember { mutableStateListOf<ScanLine>() }
    var date by remember { mutableStateOf<LocalDate?>(null) }
    var foundDate by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf<VaultNow?>(null) }
    var saving by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var picking by remember { mutableStateOf(false) }
    var cameraFile by remember { mutableStateOf<File?>(null) }

    fun use(uri: Uri) {
        photo = uri; reading = true; read = false; lines.clear(); jpeg = null
        scope.launch {
            val today = LocalDate.now()
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = shrunkJpeg(ctx, uri)
                    jpeg = bytes
                    val page = if (key != null) {
                        val d = PhoneBrain.vision(key, PageScan.system(today), Base64.encodeToString(bytes, Base64.NO_WRAP), "image/jpeg",
                            PageScan.PROMPT, seconds = 90L, model = PhoneBrain.CLEVER)
                        prefs.spend("Scan", PhoneBrain.costUsd(PhoneBrain.CLEVER, d.inTok, d.outTok))
                        PageScan.parse(d.reply, today) ?: error("Couldn't make sense of that page")
                    } else PageRead(null, PageScan.fromRapidLog(RapidLog.page(readPage(ctx, uri), today)))
                    page to vault?.let { v -> runCatching { vaultNow(ctx, v) }.getOrNull() }
                }
            }
            reading = false; read = true
            r.onSuccess { (page, n) ->
                lines.addAll(page.lines); date = page.date ?: today; foundDate = page.date != null; now = n
            }.onFailure { snack.showSnackbar(if (key != null) PhoneBrain.failure(prefs.assistantName, it, viaServer = false, seconds = 90L) else "Couldn't read the photo: ${it.message}") }
        }
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraFile
        if (ok && f != null) use(Uri.fromFile(f))
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(::use) }
    val finder = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) GmsDocumentScanningResult.fromActivityResultIntent(res.data)?.pages?.firstOrNull()?.imageUri?.let(::use)
    }
    fun takePhoto() {
        val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
        val f = File.createTempFile("scan", ".jpg", dir)
        cameraFile = f
        camera.launch(FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f))
    }
    /** Google's page finder (edges, flattening, snaps when steady); the plain camera if it isn't there. */
    fun scan() {
        val a = ctx.findActivity() ?: return takePhoto()
        val opts = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true).setPageLimit(1)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_BASE)
            .build()
        GmsDocumentScanning.getClient(opts).getStartScanIntent(a)
            .addOnSuccessListener { finder.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { takePhoto() }
    }
    LaunchedEffect(Unit) { if (photo == null) scan() }

    val day = date ?: LocalDate.now()
    val rows = lines.map { l ->
        val n = now
        ScanRow(
            l,
            n != null && PageScan.already(l, day, n.taskTexts, n.events, n.inbox),
            if (l.kind == ScanKind.DONE && n != null) PageScan.matchTask(l.text, n.open) else null,
        )
    }

    fun save() {
        val uri = vault ?: run { scope.launch { snack.showSnackbar("Pick your vault folder in Settings first") }; return }
        val keep = rows.filter { it.saves }
        if (keep.isEmpty()) return
        saving = true
        val bytes = jpeg
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val w = VaultWriter(ctx, uri)
                    val v = appVault(ctx, uri)
                    var link: String? = null
                    if (bytes != null) {
                        v.mkdirs(SCANS)
                        val path = v.create(SCANS, "Scan $day " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("HHmm")), "jpg")
                        v.writeBytes(path, bytes)
                        link = path.substringAfterLast('/')
                    }
                    var events = 0
                    keep.forEach { row ->
                        val l = row.line
                        when (l.kind) {
                            ScanKind.TASK, ScanKind.IDEA -> w.addTask(PageScan.taskText(l), day.toString())
                            ScanKind.EVENT -> {
                                val e = PageScan.event(l, day)
                                AppEvents.add(v, e)
                                if (prefs.eventsToProton) runCatching { InboxSort.askCalendar(v, AppEvents.ask(e)) }
                                events++
                            }
                            ScanKind.DONE -> row.match?.let { t -> runCatching { w.completeTask(t) } }
                            ScanKind.NOTE -> {}
                        }
                    }
                    val notes = keep.filter { it.line.kind == ScanKind.NOTE }.map { "  - " + it.line.text.replace("\n", " ") }
                    w.appendInbox(listOf("- 📓 Notebook " + day.format(DAY) + (link?.let { " [[$it]]" } ?: "")) + notes)
                    if (events > 0) runCatching { CalendarSync.refreshApp(ctx, uri) }
                    keep.size
                }
            }
            saving = false
            r.onSuccess { n -> snack.showSnackbar(if (n == 1) "Added 1 from your notebook" else "Added $n from your notebook"); onBack() }
                .onFailure { snack.showSnackbar("Failed: ${it.message}") }
        }
    }

    BackHandler { onBack() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Muted) }
            Text(if (lines.isEmpty()) "Scan a page" else "Review scan", fontSize = TextTitle, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        }

        val shot = photo
        if (shot == null) {
            Text("• task  ○ event  – note  ★ idea  × done", fontSize = TextSmall, color = Muted, modifier = Modifier.padding(bottom = 12.dp))
            if (key == null) Text("Add your Claude key in Settings › Jarvis › Advanced for the best reading of handwriting. Without it the page is read on the phone.",
                fontSize = TextSmall, color = Amber, modifier = Modifier.padding(bottom = 12.dp))
            Text("📓 Scan a page", color = OnPrimary, fontSize = TextBody, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clip(CircleShape).background(Primary).clickable { scan() }.padding(vertical = 14.dp))
            Text("🖼 Pick from photos", color = Muted, fontSize = TextBody, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 10.dp).fillMaxWidth().clip(CircleShape).border(1.dp, Outline, CircleShape)
                    .clickable { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.padding(vertical = 13.dp))
            return@Column
        }

        when {
            reading -> {
                AsyncImage(shot, "Scanned page", contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, Outline, RoundedCornerShape(16.dp)))
                Text(if (key != null) "Claude is reading your page…" else "Reading the page…", color = Muted, fontSize = TextBody, modifier = Modifier.padding(vertical = 12.dp))
            }
            read && lines.isEmpty() -> Text("No writing found. Try again in better light, flat on the table.", color = Muted, fontSize = TextBody,
                modifier = Modifier.padding(vertical = 12.dp))
            lines.isNotEmpty() -> {
                Text(day.format(DAY) + " · ${lines.size} line" + (if (lines.size == 1) "" else "s") + " · tap any line to edit",
                    color = Muted, fontSize = TextSmall, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp).clickable { picking = true })
                val unsure = lines.sumOf { it.unsure.size }
                val warn = listOfNotNull(
                    if (!foundDate) "No date box found, so it's dated today. Tap the date to change it." else null,
                    if (unsure > 0) "$unsure word" + (if (unsure == 1) "" else "s") + " Claude wasn't sure of " + (if (unsure == 1) "is" else "are") + " in amber. Tap to fix." else null,
                )
                warn.forEach { w ->
                    Text(w, fontSize = TextSmall, color = Color(0xFFF2D49A), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(12.dp)).background(AmberTint).border(1.dp, Color(0xFF5C4A22), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp))
                }
                rows.forEachIndexed { i, row -> ScanCard(row, onMark = {
                    val ks = ScanKind.values()
                    lines[i] = row.line.copy(kind = ks[(row.line.kind.ordinal + 1) % ks.size])
                }, onEdit = { editing = i }, onDrop = { lines.removeAt(i) }) }
            }
        }

        val count = rows.count { it.saves }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Retake", color = TextMain, fontSize = TextBody, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).border(1.dp, Outline, RoundedCornerShape(14.dp))
                    .clickable(enabled = !reading && !saving) { scan() }.padding(vertical = 13.dp))
            val can = !reading && !saving && count > 0
            Text(when { saving -> "Adding…"; count == 0 && lines.isNotEmpty() -> "Nothing new"; else -> "Add all $count" },
                color = OnPrimary, fontSize = TextBody, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.weight(2f).clip(RoundedCornerShape(14.dp)).background(if (can) Primary else Primary.copy(alpha = 0.4f))
                    .clickable(enabled = can) { save() }.padding(vertical = 13.dp))
        }
    }

    if (picking) PickDateDialog(day, { d -> d?.let { date = it; foundDate = true }; picking = false }, { picking = false })

    editing?.let { i ->
        val l = lines.getOrNull(i) ?: run { editing = null; return@let }
        var t by remember(i) { mutableStateOf(l.text) }
        var tm by remember(i) { mutableStateOf(l.time?.format(HM) ?: "") }
        AlertDialog(
            onDismissRequest = { editing = null }, containerColor = Surface1,
            title = { Text("Fix the line") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(t, { t = it }, minLines = 2, colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                    if (l.kind == ScanKind.EVENT) OutlinedTextField(tm, { tm = it }, label = { Text("Time (HH:MM, blank for all day)") },
                        singleLine = true, colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    lines[i] = l.copy(text = t.trim(), time = if (l.kind == ScanKind.EVENT) PageScan.time(tm) else l.time, unsure = emptyList())
                    editing = null
                }, enabled = t.isNotBlank()) { Text("Done", color = Primary) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel", color = Muted) } }
        )
    }
}

/** One line on the Review screen (paper-planner-v1): its mark (tap to change), the words with unsure ones in amber, and where it goes. */
@Composable
private fun ScanCard(row: ScanRow, onMark: () -> Unit, onEdit: () -> Unit, onDrop: () -> Unit) {
    val l = row.line
    val faded = !row.saves
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(Surface1)
            .border(1.dp, Outline, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onMark), contentAlignment = Alignment.Center) {
            Text(l.kind.mark, fontSize = TextTitle, color = Amber)
        }
        Column(Modifier.weight(1f).clickable(onClick = onEdit)) {
            val words = highlighted(l.text + (l.time?.let { " · " + it.format(HM) } ?: ""), l.unsure)
            Text(words, fontSize = TextBody, color = if (faded) Muted else TextMain,
                textDecoration = if (l.kind == ScanKind.DONE) TextDecoration.LineThrough else null)
            val (sub, chip) = when {
                row.already -> "Already added" to "skipped"
                l.kind == ScanKind.DONE && row.match == null -> "No open task matches" to "skipped"
                l.kind == ScanKind.DONE -> "Marks done" to "already in Tasks"
                else -> l.kind.label to l.kind.goes
            }
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(sub, fontSize = TextCaption, color = Muted)
                val (bg, fg) = when {
                    faded || l.kind == ScanKind.DONE -> Surface2 to Muted
                    l.kind == ScanKind.EVENT -> TaskTint to Green
                    l.kind == ScanKind.IDEA -> VioletTint to Violet
                    l.kind == ScanKind.NOTE -> Surface2 to Muted
                    else -> PrimaryTint to Primary
                }
                Text(chip, fontSize = TextCaption, color = fg, modifier = Modifier.clip(CircleShape).background(bg).padding(horizontal = 8.dp, vertical = 1.dp))
            }
        }
        Text("✕", color = Muted, fontSize = TextBody, modifier = Modifier.clip(CircleShape).clickable(onClick = onDrop).padding(4.dp))
    }
}

/** [text] with each of [unsure] picked out in amber. */
private fun highlighted(text: String, unsure: List<String>): AnnotatedString = buildAnnotatedString {
    val marks = unsure.flatMap { w -> Regex(Regex.escape(w)).findAll(text).map { it.range }.toList() }.sortedBy { it.first }
    var at = 0
    marks.forEach { r ->
        if (r.first < at) return@forEach
        append(text.substring(at, r.first))
        withStyle(SpanStyle(color = Color(0xFFFFD48A), background = AmberTint)) { append(text.substring(r.first, r.last + 1)) }
        at = r.last + 1
    }
    append(text.substring(at))
}
