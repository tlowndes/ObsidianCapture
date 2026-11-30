package uk.tomlowndes.capture

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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

/** Inventory (inventory-v1-phone): search by tag number or name, filter by category, add, edit, mark gone. */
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
        cats = withContext(Dispatchers.IO) { runCatching { InventoryStore.loadAll(appVault(ctx, uri)) }.getOrDefault(emptyList()) }
    }

    /** Applies [change] to the categories straight away, then writes each touched category once, behind one lock. */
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
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search by number, name or place") },
        )
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        listOf(cat, item.where, "×${item.qty}").filter { it.isNotBlank() }.joinToString(" · "),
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
            categories = all.map { it.name }.ifEmpty { Inventory.STARTER },
            onDismiss = { addOpen = false },
            onAdd = { cat, name, where, qty ->
                applyChange { cs -> Inventory.add(cs, cat, name, where, qty).first }
                addOpen = false
            },
        )
    }
}

@Composable
private fun ItemDialog(item: InvItem, categories: List<String>, onDismiss: () -> Unit, onSave: (InvItem, String?) -> Unit, onGone: () -> Unit) {
    var name by remember { mutableStateOf(item.name) }
    var where by remember { mutableStateOf(item.where) }
    var qty by remember { mutableStateOf(item.qty.toString()) }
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
                OutlinedTextField(notes, { notes = it }, label = { Text("Notes") })
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { c -> FilterChip(selected = cat == c, onClick = { cat = if (cat == c) null else c }, label = { Text(c) }) }
                }
                TextButton(onClick = onGone) { Text("Mark as gone") }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(item.copy(name = name.trim(), where = where.trim(), qty = qty.toIntOrNull()?.coerceAtLeast(1) ?: 1, notes = notes.trim()), cat)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AddDialog(categories: List<String>, onDismiss: () -> Unit, onAdd: (String, String, String, Int) -> Unit) {
    var name by remember { mutableStateOf("") }
    var where by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("1") }
    var cat by remember { mutableStateOf(categories.firstOrNull() ?: "Other") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New item") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("Item") }, singleLine = true)
                OutlinedTextField(where, { where = it }, label = { Text("Where") }, singleLine = true)
                OutlinedTextField(qty, { qty = it.filter(Char::isDigit) }, label = { Text("Quantity") }, singleLine = true)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { c -> FilterChip(selected = cat == c, onClick = { cat = c }, label = { Text(c) }) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onAdd(cat, name, where, qty.toIntOrNull() ?: 1) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
