package uk.tomlowndes.capture

import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Inventory (inventory-v2): search, filter, add with photo and AI identify, edit, mark gone, totals. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InventoryView(vault: Uri?, snack: SnackbarHostState, onChanged: () -> Unit = {}, onBack: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val writeLock = remember { Mutex() }
    var cats by remember { mutableStateOf<List<InvCategory>?>(null) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<InvItem?>(null) }
    var addOpen by remember { mutableStateOf(false) }

    LaunchedEffect(vault, reload) {
        val uri = vault ?: return@LaunchedEffect
        cats = runCatching { VaultMirror.load(ctx, uri, { cats = it }) { v -> InventoryStore.loadAll(v) } }.getOrDefault(emptyList())
    }

    /** Applies [change] at once, then writes each category that changed, one write at a time. */
    fun applyChange(change: (List<InvCategory>) -> List<InvCategory>) {
        val uri = vault ?: return
        val before = cats ?: return
        val after = change(before)
        cats = after
        val touched = after.filter { it != before.firstOrNull { b -> b.name == it.name } }
        scope.launch {
            writeLock.withLock {
                withContext(Dispatchers.IO) {
                    runCatching { val v = appVault(ctx, uri); touched.forEach { InventoryStore.save(v, it) } }
                }.onSuccess { onChanged() }.onFailure { snack.showSnackbar("Couldn't save: ${it.message}") }
            }
        }
    }

    val all = cats.orEmpty()
    val totals = InventoryTotals(all)
    val shown = (if (query.isBlank()) all.flatMap { c -> c.items.filter { !it.gone }.map { c.name to it } }
        else Inventory.search(all, query).map { i -> (all.first { c -> c.items.any { it.no == i.no } }.name) to i })
        .filter { filter == null || it.first == filter }

    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("‹ Hangar") }
                Text("Inventory", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
            }
            TextButton(onClick = { addOpen = true }, enabled = vault != null) { Text("+ Add") }
        }
        Text(totals, style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search by number, name or place") },
        )
        FlowRow(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("All") })
            all.forEach { c ->
                FilterChip(selected = filter == c.name, onClick = { filter = c.name }, label = { Text("${c.name} · ${c.items.count { !it.gone }}") })
            }
        }
        LazyColumn {
            items(shown, key = { it.second.no }) { (cat, item) ->
                Column(Modifier.fillMaxWidth().clickable { editing = item }.padding(vertical = 10.dp)) {
                    Text("${Inventory.tag(item.no)}  ${item.name}")
                    Text(
                        listOfNotNull(cat, item.where.ifBlank { null }, "×${item.qty}", item.price?.let { "£%.2f".format(it) }).joinToString(" · "),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    )
                }
                HorizontalDivider()
            }
        }
    }

    editing?.let { item ->
        ItemDialog(
            item = item,
            categories = all.map { it.name },
            currentCategory = all.firstOrNull { c -> c.items.any { it.no == item.no } }?.name.orEmpty(),
            onDismiss = { editing = null },
            onSave = { updated, toCat ->
                applyChange { cs ->
                    val edited = Inventory.edit(cs, updated)
                    if (toCat != null) Inventory.move(edited, updated.no, toCat) else edited
                }
                editing = null
            },
            onGone = { applyChange { Inventory.markGone(it, item.no) }; editing = null },
        )
    }

    if (addOpen) {
        AddDialog(
            vault = vault,
            categories = all.map { it.name }.ifEmpty { Inventory.STARTER },
            nextNo = Inventory.nextNo(all),
            onDismiss = { addOpen = false },
            onAdd = { cat, newCat, name, where, qty, price, bought, warranty, photo ->
                val chosen = newCat?.takeIf { it.isNotBlank() } ?: cat
                applyChange { cs ->
                    val withCat = Inventory.newCategory(cs, chosen)
                    val no = Inventory.nextNo(all)
                    val photoPath = photo?.let { "Photos/${Inventory.tag(no)}.jpg" }
                    val (next, _) = Inventory.add(withCat, chosen, name, where, qty, photo = photoPath, price = price, bought = bought, warrantyUntil = warranty)
                    if (photo != null) savePhoto(ctx, vault, no, photo)
                    next
                }
                addOpen = false
                reload++
            },
            onNewCategory = { name -> applyChange { Inventory.newCategory(it, name) } },
        )
    }
}

private fun InventoryTotals(cats: List<InvCategory>): String {
    val t = Inventory.totals(cats, LocalDate.now())
    val soon = if (t.warrantiesSoon.isEmpty()) "" else " · ${t.warrantiesSoon.size} warranty ending soon"
    return "${t.items} items · worth £%.0f (${t.priced} priced)".format(t.worth) + soon
}

/** Writes the photo beside the category files, named by tag, e.g. Photos/0143.jpg. */
private fun savePhoto(ctx: android.content.Context, vault: Uri?, no: Int, bytes: ByteArray) {
    val uri = vault ?: return
    runCatching {
        val v = appVault(ctx, uri)
        v.mkdirs(Inventory.PHOTOS)
        v.writeBytes("${Inventory.PHOTOS}/${Inventory.tag(no)}.jpg", bytes)
    }
}

@Composable
private fun ItemDialog(
    item: InvItem, categories: List<String>, currentCategory: String,
    onDismiss: () -> Unit, onSave: (InvItem, String?) -> Unit, onGone: () -> Unit,
) {
    var name by remember { mutableStateOf(item.name) }
    var where by remember { mutableStateOf(item.where) }
    var qty by remember { mutableStateOf(item.qty.toString()) }
    var price by remember { mutableStateOf(item.price?.let { "%.2f".format(it) }.orEmpty()) }
    var bought by remember { mutableStateOf(item.bought?.toString().orEmpty()) }
    var warranty by remember { mutableStateOf(item.warrantyUntil?.toString().orEmpty()) }
    var notes by remember { mutableStateOf(item.notes) }
    var cat by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tag ${Inventory.tag(item.no)}") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("Item") }, singleLine = true)
                OutlinedTextField(where, { where = it }, label = { Text("Where") }, singleLine = true)
                OutlinedTextField(qty, { qty = it.filter(Char::isDigit) }, label = { Text("Quantity") }, singleLine = true)
                OutlinedTextField(price, { price = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Price (£)") }, singleLine = true)
                OutlinedTextField(bought, { bought = it }, label = { Text("Bought (yyyy-mm-dd)") }, singleLine = true)
                OutlinedTextField(warranty, { warranty = it }, label = { Text("Warranty until (yyyy-mm-dd)") }, singleLine = true)
                OutlinedTextField(notes, { notes = it }, label = { Text("Notes") })
                FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { c ->
                        FilterChip(selected = (cat ?: currentCategory) == c, onClick = { cat = c }, label = { Text(c) })
                    }
                }
                TextButton(onClick = onGone) { Text("Mark as gone") }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    item.copy(
                        name = name.trim(), where = where.trim(), qty = qty.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                        price = price.toDoubleOrNull(), bought = bought.toDateOrNull(), warrantyUntil = warranty.toDateOrNull(),
                        notes = notes.trim(),
                    ),
                    cat?.takeIf { it != currentCategory },
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddDialog(
    vault: Uri?, categories: List<String>, nextNo: Int, onDismiss: () -> Unit,
    onAdd: (String, String?, String, String, Int, Double?, LocalDate?, LocalDate?, ByteArray?) -> Unit,
    onNewCategory: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val key = remember { SecretStore(ctx).claudeKey?.takeIf { it.isNotBlank() } }
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    var identifying by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var where by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("1") }
    var price by remember { mutableStateOf("") }
    var bought by remember { mutableStateOf("") }
    var warranty by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf(categories.firstOrNull() ?: "Other") }
    var newCat by remember { mutableStateOf("") }
    var addingCat by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        photoUri = uri
        identifying = true; note = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = shrunkJpeg(ctx, uri)
                    InventoryIdentify.fromLabels(InventoryLabeler.labels(bytes), categories)?.let { return@runCatching bytes to it }
                    val k = key ?: return@runCatching bytes to null
                    val d = PhoneBrain.vision(
                        k, InventoryIdentify.system(categories), Base64.encodeToString(bytes, Base64.NO_WRAP),
                        "image/jpeg", InventoryIdentify.PROMPT,
                    )
                    AppPrefs(ctx).spend("Inventory", PhoneBrain.costUsd(PhoneBrain.FAST, d.inTok, d.outTok))
                    bytes to InventoryIdentify.parse(d.reply)
                }
            }
            identifying = false
            result.onSuccess { (bytes, g) ->
                photo = bytes
                if (g == null) note = if (key == null) "Add your Claude key in Settings › Jarvis › Advanced to identify photos." else "Couldn't tell what it is. Type it in."
                else {
                    if (name.isBlank()) name = g.name
                    InventoryIdentify.categoryFor(g, categories)?.let { c ->
                        if (categories.any { it.equals(c, true) }) cat = categories.first { it.equals(c, true) } else { newCat = c; addingCat = true }
                    }
                    note = "Guessed ${g.name}. Check it and save."
                }
            }.onFailure { note = "Couldn't identify that one. Type it in." }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New item · Tag ${Inventory.tag(nextNo)}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = vault != null) {
                        Text(if (photo == null) "📷 Add photo" else "📷 Change photo")
                    }
                    if (identifying) Text("Identifying…", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                }
                note?.let { Text(it, style = androidx.compose.material3.MaterialTheme.typography.bodySmall) }
                OutlinedTextField(name, { name = it }, label = { Text("Item") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { c -> FilterChip(selected = cat == c, onClick = { cat = c }, label = { Text(c) }) }
                    FilterChip(selected = addingCat, onClick = { addingCat = !addingCat }, label = { Text("+ New") })
                }
                if (addingCat) {
                    OutlinedTextField(newCat, { newCat = it }, label = { Text("New category name") }, singleLine = true)
                }
                OutlinedTextField(where, { where = it }, label = { Text("Where") }, singleLine = true)
                OutlinedTextField(qty, { qty = it.filter(Char::isDigit) }, label = { Text("Quantity") }, singleLine = true)
                OutlinedTextField(price, { price = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Price (£, optional)") }, singleLine = true)
                OutlinedTextField(bought, { bought = it }, label = { Text("Bought (yyyy-mm-dd, optional)") }, singleLine = true)
                OutlinedTextField(warranty, { warranty = it }, label = { Text("Warranty until (optional)") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && !identifying && (!addingCat || newCat.isNotBlank()),
                onClick = {
                    onAdd(
                        cat, if (addingCat) newCat.trim() else null, name, where, qty.toIntOrNull() ?: 1,
                        price.toDoubleOrNull(), bought.toDateOrNull(), warranty.toDateOrNull(), photo,
                    )
                },
            ) { Text("Save as ${Inventory.tag(nextNo)}") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun String.toDateOrNull(): LocalDate? = takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it.trim()) }.getOrNull() }
