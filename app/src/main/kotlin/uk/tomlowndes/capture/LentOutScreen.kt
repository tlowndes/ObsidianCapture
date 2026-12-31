package uk.tomlowndes.capture

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

// ---- Lent Out: who's got what (lent-out-tile-v1). Loans are ordinary tasks in Quick Task; this is another view of them. ----

/** The open loans, and the changes the page and the Deck card can make to them. Each change can be undone. */
internal class LoanBook(
    private val ctx: Context, private val vault: Uri?, private val prefs: AppPrefs, private val snack: SnackbarHostState,
    private val scope: CoroutineScope, private val onChanged: () -> Unit,
) {
    /** Null until they've been read. */
    var loans by mutableStateOf<List<OpenLoan>?>(null)
        private set

    suspend fun load() {
        val uri = vault ?: return
        withContext(Dispatchers.IO) { runCatching { Loan.open(VaultWriter(ctx, uri).listTasks()) } }
            .onSuccess { loans = it }.onFailure { if (loans == null) snack.showSnackbar("Couldn't read your loans: ${it.message}") }
    }

    /** Got it back, or given back: ticks the task. The row goes at once. */
    fun back(l: OpenLoan) {
        loans = loans?.minus(l)
        change(if (l.lent) "${l.item} is back" else "${l.item} given back") { TaskOps.complete(it, l.task, prefs.recurring) }
    }

    fun longer(l: OpenLoan) = change { TaskOps.move(it, l.task, Loan.longer(l.task.due, LocalDate.now())) }

    fun add(loan: Loan, onDone: () -> Unit) {
        val uri = vault ?: return
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { VaultWriter(ctx, uri).addTask(loan.taskText(), loan.due.toString()) } }
                .onSuccess { onDone(); changed(); snack.showSnackbar("Loan saved · ask ${dueLabel(loan.due)}", duration = SnackbarDuration.Short) }
                .onFailure { snack.showSnackbar("Couldn't save it: ${it.message}") }
        }
    }

    private suspend fun changed() { load(); onChanged() }

    private fun change(says: String? = null, op: (VaultWriter) -> TaskChange) {
        val uri = vault ?: return
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { op(VaultWriter(ctx, uri)) } }
            changed()
            val c = r.getOrElse { snack.showSnackbar("Failed: ${it.message}"); return@launch }
            if (snack.showSnackbar(says ?: c.message, "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                withContext(Dispatchers.IO) { runCatching { c.undo(VaultWriter(ctx, uri)) } }.onFailure { snack.showSnackbar("Couldn't undo: ${it.message}") }
                changed()
            }
        }
    }
}

@Composable
internal fun rememberLoans(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, refresh: Int = 0, onChanged: () -> Unit = {}): LoanBook {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val changed by rememberUpdatedState(onChanged)
    val book = remember(vault) { LoanBook(ctx, vault, prefs, snack, scope) { changed() } }
    LaunchedEffect(book, refresh) { book.load() }
    return book
}

/** When it's due back, amber once it is. */
@Composable
internal fun LoanWhen(l: OpenLoan, today: LocalDate) =
    Text(l.whenWord(today), fontSize = TextLink, fontWeight = FontWeight.SemiBold, color = if (l.isDue(today)) Amber else Muted, maxLines = 1)

/**
 * A loan's buttons, on its row in Tasks and on this page: "Got it back" (or "Give back" for a borrowed one) ticks it,
 * "Give them longer" pushes the date out two weeks, and a lent one can "Ask for it back", which shares a short note.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LoanButtons(t: TaskItem, modifier: Modifier = Modifier, onBack: () -> Unit, onLonger: () -> Unit) {
    val ctx = LocalContext.current
    val l = remember(t) { Loan.open(listOf(t)).firstOrNull() } ?: return
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AppChip(true, onBack, { Text(if (l.lent) "Got it back" else "Give back", fontSize = TextSmall) })
        AppChip(false, onLonger, { Text(if (l.lent) "Give them longer" else "Keep it longer", fontSize = TextSmall) })
        if (l.lent) AppChip(false, {
            val text = "Hi, no rush, but could I have the ${l.item.lowercase()} back when you've finished with it?"
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }, { Text("Ask for it back", fontSize = TextSmall) })
    }
}

/** Lent, then borrowed, soonest back first. The one due next has its buttons open; tap any other for its own. */
@Composable
fun LentOutScreen(vault: Uri?, prefs: AppPrefs, snack: SnackbarHostState, onBack: () -> Unit) {
    val today = LocalDate.now()
    val book = rememberLoans(vault, prefs, snack)
    var adding by remember { mutableStateOf(false) }
    /** The loan with its buttons open: null is the one due next, and empty is none. */
    var opened by remember { mutableStateOf<String?>(null) }
    val loans = book.loans
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        PageHead("Lent Out", onBack, sub = loans?.takeIf { it.isNotEmpty() }?.let { Loan.totals(it) })
        if (vault == null) { NoVault(); return@Column }
        if (loans == null) { LoadingLine(); return@Column }
        if (loans.isEmpty()) { EmptyState("Nothing lent or borrowed", "Add one here, or type \"lent drill to Sam\" in Quick Capture.", "Add a loan") { adding = true }; return@Column }
        val open = opened ?: loans.first().task.raw
        listOf("Lent" to loans.filter { it.lent }, "Borrowed" to loans.filter { !it.lent }).forEach { (name, group) ->
            if (group.isEmpty()) return@forEach
            SectionLabel(name)
            group.forEach { l ->
                val isOpen = l.task.raw == open
                SurfaceCard(Modifier.padding(bottom = 10.dp), onClick = { opened = if (isOpen) "" else l.task.raw }) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(l.title, fontSize = TextBody, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(l.sub, fontSize = TextSmall, color = Muted, modifier = Modifier.padding(top = 2.dp))
                        }
                        LoanWhen(l, today)
                    }
                    if (isOpen) LoanButtons(l.task, Modifier.padding(top = 10.dp), onBack = { opened = null; book.back(l) }, onLonger = { opened = null; book.longer(l) })
                }
            }
        }
        AddLink("＋ Add a loan") { adding = true }
        PageNote("Tap one for its buttons. They're tasks in your Quick Task note, so they show in Tasks too.")
    }
    if (adding) DeckSheet({ adding = false }, full = true) { AddLoan(today) { loan -> book.add(loan) { adding = false } } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddLoan(today: LocalDate, onAdd: (Loan) -> Unit) {
    var kind by remember { mutableIntStateOf(0) }
    var item by remember { mutableStateOf("") }
    var person by remember { mutableStateOf("") }
    val month = today.plusMonths(Loan.DEFAULT_MONTHS)
    val fortnight = today.plusWeeks(2)
    var due by remember { mutableStateOf(month) }
    var picking by remember { mutableStateOf(false) }
    val lent = kind == 0
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Add a loan", fontSize = TextTitle, fontWeight = FontWeight.Bold)
        Segments(listOf("I lent it", "I borrowed it"), kind) { kind = it }
        OutlinedTextField(item, { item = it }, singleLine = true, label = { Text("What") }, colors = fieldColors(), shape = CardShape, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next))
        OutlinedTextField(person, { person = it }, singleLine = true, label = { Text(if (lent) "Who to" else "Who from") }, colors = fieldColors(), shape = CardShape, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done))
        SectionLabel(if (lent) "Back by" else "Give back by")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppChip(due == fortnight, { due = fortnight }, { Text("2 weeks", fontSize = TextSmall) })
            AppChip(due == month, { due = month }, { Text("1 month", fontSize = TextSmall) })
            AppChip(due != fortnight && due != month, { picking = true }, { Text("Pick date", fontSize = TextSmall) })
        }
        Text(Loan.day(due), fontSize = TextSmall, color = Muted)
        var saving by remember { mutableStateOf(false) }
        WideButton("Add loan", enabled = !saving && item.isNotBlank() && person.isNotBlank()) {
            saving = true
            onAdd(Loan(if (lent) Loan.Kind.LENT else Loan.Kind.BORROWED, item.trim(), person.trim(), today, due))
        }
    }
    if (picking) PickDateDialog(due, { d -> if (d != null) due = d; picking = false }) { picking = false }
}
