package uk.tomlowndes.capture

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Each drink keeps one of these, by its place in the list. */
private fun drinkColour(i: Int) = listOf(Primary, Amber, Green, Violet, Coral, Pink)[i % 6]

/** One change to the drinks, then a fresh read and the widget told. The Deck's card and the page share it. */
internal suspend fun changeDrinks(ctx: Context, uri: Uri, work: (Vault) -> Unit): Result<HabitsNote> =
    withContext(Dispatchers.IO) { runCatching { val v = appVault(ctx, uri); work(v); Habits.load(v) } }.onSuccess { DrinkWidgets.changed(ctx) }

/** The Drinks tool (drinks-v1): one big button per drink, with Undo, and Edit for names and caffeine. */
@Composable
fun DrinksScreen(vault: Uri?, snack: SnackbarHostState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<HabitsNote?>(null) }
    var editing by remember { mutableStateOf(false) }
    val today = LocalDate.now()

    LaunchedEffect(vault) {
        val uri = vault ?: return@LaunchedEffect
        note = runCatching { VaultMirror.load(ctx, uri, { note = it }) { v -> Habits.load(v) } }.getOrNull()
    }

    /** One vault change, then a fresh read and the widget and Deck told. */
    suspend fun change(work: (Vault) -> Unit): Boolean {
        val uri = vault ?: return false
        val fresh = changeDrinks(ctx, uri, work)
        fresh.onSuccess { note = it }
            .onFailure { snack.showSnackbar("Couldn't save it: ${it.message}") }
        return fresh.isSuccess
    }

    fun add(d: Drink) = scope.launch {
        if (!change { Drinks.add(it, today, d) }) return@launch
        val n = note?.let { Drinks.count(it, d, today) } ?: return@launch
        snack.currentSnackbarData?.dismiss()
        if (snack.showSnackbar("${d.name} added. $n today.", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed)
            change { Drinks.add(it, today, d, -1) }
    }

    fun save(list: DrinkList, renames: Map<String, String> = emptyMap()) = scope.launch { change { Drinks.save(it, list, renames) } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        PageHead(if (editing) "Edit drinks" else "Drinks", { if (editing) editing = false else onBack() },
            sub = if (editing) null else today.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)), back = if (editing) "Drinks" else LocalBackTo.current) {
            if (note != null) HeadAction(if (editing) "Done" else "Edit") { editing = !editing }
        }
        if (vault == null) { NoVault(); return@Column }
        val n = note
        if (n == null) { LoadingLine(); return@Column }
        if (editing) EditDrinks(n.drinks) { list, renames -> save(list, renames) }
        else {
            n.drinks.drinks.forEachIndexed { i, d ->
                val count = Drinks.count(n, d, today)
                val sub = when {
                    d.water -> "${Habits.litres(n.day(today).waterMl)} L of ${Habits.litres(n.waterGoalMl)} L"
                    else -> "today"
                }
                BigDrink(d, count, sub, drinkColour(i)) { add(d) }
            }
            val mg = Drinks.caffeineMg(n, today)
            if (mg > 0) Text("Caffeine today: $mg mg", color = Muted, fontSize = TextSmall, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
            WideButton("＋ Add a drink", primary = false) { editing = true }
        }
        Box(Modifier.padding(bottom = 90.dp))
    }
}

/** The whole card adds one, so it's an easy target. */
@Composable
private fun BigDrink(d: Drink, count: Int, sub: String, colour: Color, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(CardShape).background(Surface1)
            .border(1.dp, Outline, CardShape).clickable(onClick = onAdd)
            .semantics { contentDescription = "Add one ${d.name}. $count today" }.padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(d.emoji.ifEmpty { "•" }, fontSize = TextHero)
        Column(Modifier.weight(1f)) {
            Text(d.name, fontSize = TextBody, fontWeight = FontWeight.SemiBold)
            Text(sub, color = Muted, fontSize = TextSmall, modifier = Modifier.padding(top = 2.dp))
        }
        Text("$count", color = colour, fontSize = TextHero, fontWeight = FontWeight.Bold)
        Box(Modifier.clip(PillShape).background(Primary).padding(horizontal = 20.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
            Text("＋", color = OnPrimary, fontSize = TextTitle, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun EditDrinks(list: DrinkList, save: (DrinkList, Map<String, String>) -> Unit) {
    /** The drink being renamed, or a blank one being added. */
    var renaming by remember { mutableStateOf<Drink?>(null) }
    var dosing by remember { mutableStateOf<Drink?>(null) }

    SectionLabel("Your drinks")
    list.drinks.forEach { d ->
        LineRow(d.label, onClick = { renaming = d }, trailing = { Text("Rename", color = Muted, fontSize = TextSmall) })
    }
    AddLink("＋ Add a drink") { renaming = Drink("", Drinks.ICONS.first()) }

    SectionLabel("Caffeine · optional")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        RowSurface("Count caffeine", "Adds a line to the receipt.", trailing = { AppSwitch(list.caffeine) { save(list.copy(caffeine = it), emptyMap()) } })
        if (list.caffeine) list.drinks.filter { !it.water }.forEach { d ->
            RowSurface(d.name, "in one", link = if (d.mg > 0) "${d.mg} mg" else "Add mg", linkColour = if (d.mg > 0) TextMain else Primary, onClick = { dosing = d })
        }
    }
    if (list.caffeine) PageNote("Type the figure from the can or packet.")

    renaming?.let { old ->
        val adding = old.name.isEmpty()
        var name by remember(old) { mutableStateOf(old.name) }
        var emoji by remember(old) { mutableStateOf(old.emoji) }
        val clean = Drinks.cleanName(name)
        val taken = list.drinks.any { it.name != old.name && it.name.equals(clean, true) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(if (adding) "Add a drink" else "Rename drink") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") })
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Drinks.ICONS.forEach { i ->
                            Text(i, fontSize = TextTitle, modifier = Modifier.clip(CircleShape)
                                .background(if (i == emoji) PrimaryTint else Color.Transparent).clickable { emoji = i }.padding(5.dp))
                        }
                    }
                    if (taken) Text("You already have that one.", color = Amber, fontSize = TextSmall, modifier = Modifier.padding(top = 6.dp))
                    if (!adding && !old.water) Text("Remove from the list", color = Amber, fontSize = TextBody,
                        modifier = Modifier.padding(top = 12.dp).clickable { save(list.copy(drinks = list.drinks - old), emptyMap()); renaming = null }.padding(vertical = 4.dp))
                }
            },
            confirmButton = {
                TextButton(enabled = clean.isNotEmpty() && !taken, onClick = {
                    val next = old.copy(name = clean, emoji = emoji)
                    if (adding) save(list.copy(drinks = list.drinks + next), emptyMap())
                    else save(
                        list.copy(drinks = list.drinks.map { if (it == old) next else it }),
                        if (clean != old.name) mapOf(old.name to clean) else emptyMap(),
                    )
                    renaming = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }

    dosing?.let { d ->
        var mg by remember(d) { mutableStateOf(if (d.mg > 0) "${d.mg}" else "") }
        AlertDialog(
            onDismissRequest = { dosing = null },
            title = { Text("Caffeine in one ${d.name}") },
            text = {
                OutlinedTextField(mg, { mg = it.filter(Char::isDigit).take(4) }, singleLine = true, label = { Text("mg") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            },
            confirmButton = {
                TextButton(onClick = {
                    save(list.copy(drinks = list.drinks.map { if (it == d) d.copy(mg = mg.toIntOrNull() ?: 0) else it }), emptyMap())
                    dosing = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { dosing = null }) { Text("Cancel") } },
        )
    }
}
