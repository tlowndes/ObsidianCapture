package uk.tomlowndes.capture.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.tomlowndes.capture.InvCategory
import uk.tomlowndes.capture.InvItem
import uk.tomlowndes.capture.Inventory
import uk.tomlowndes.capture.InventoryLabel
import uk.tomlowndes.capture.InventoryStore
import uk.tomlowndes.capture.Vault

/** Inventory on Windows (inventory-v1-windows): search, filter by category, add, mark gone, and the tag label. */
@Composable
internal fun InventoryDesk(state: AppState, v: Vault) {
    val cats: List<InvCategory>? = loaded(state, "Couldn't read Inventory") { InventoryStore.loadAll(v) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<Int?>(null) }

    if (cats == null) { Sub("Reading Inventory…"); return }
    val all = cats.flatMap { c -> c.items.map { c.name to it } }
    val shown = if (query.isBlank()) all.filter { !it.second.gone }
        else Inventory.search(cats, query).map { i -> all.first { it.second.no == i.no } }
    val rows = shown.filter { filter == null || it.first == filter }
    val item = selected?.let { n -> all.firstOrNull { it.second.no == n }?.second }

    // Writes the one category that changed, then reloads the page.
    fun saveCat(name: String, updated: List<InvCategory>) {
        val c = updated.first { it.name == name }
        write(state, "Couldn't save Inventory") { InventoryStore.save(v, c) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Field(query, { query = it }, Modifier.weight(1f), placeholder = "Search by number, name or place")
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("All · ${all.count { !it.second.gone }}", selected = filter == null, small = true) { filter = null }
            cats.forEach { c ->
                Chip("${c.name} · ${c.items.count { !it.gone }}", selected = filter == c.name, small = true) { filter = c.name }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (rows.isEmpty()) Sub(if (query.isBlank()) "Nothing here yet. Add your first item." else "No match for \"$query\".")
                rows.forEach { (cat, i) ->
                    val on = selected == i.no
                    Row(
                        Modifier.fillMaxWidth().background(if (on) PrimaryTint else Surface1).clickable { selected = i.no }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(Inventory.tag(i.no), color = Primary, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.width(52.dp))
                        Column(Modifier.weight(1f)) {
                            Text(i.name, color = TextMain, fontSize = 14.sp)
                            Sub(listOf(cat, i.where, "×${i.qty}").filter { it.isNotBlank() }.joinToString(" · "))
                        }
                    }
                }
            }
            Column(Modifier.width(300.dp)) {
                if (item == null) {
                    AddItem(cats) { cat, name, where, qty ->
                        val (next, _) = Inventory.add(cats, cat, name, where, qty)
                        saveCat(cat, next)
                    }
                } else {
                    ItemDetail(item, onGone = {
                        val next = Inventory.markGone(cats, item.no)
                        val cat = all.first { it.second.no == item.no }.first
                        saveCat(cat, next)
                        selected = null
                    }, onClose = { selected = null })
                }
            }
        }
    }
}

@Composable
private fun AddItem(cats: List<InvCategory>, onAdd: (String, String, String, Int) -> Unit) {
    var name by remember { mutableStateOf("") }
    var where by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("1") }
    var cat by remember { mutableStateOf(cats.firstOrNull()?.name ?: Inventory.STARTER.first()) }
    Card {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("New item", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Field(name, { name = it }, Modifier.fillMaxWidth(), placeholder = "Item")
            Field(where, { where = it }, Modifier.fillMaxWidth(), placeholder = "Where")
            Field(qty, { qty = it.filter(Char::isDigit) }, Modifier.fillMaxWidth(), placeholder = "Quantity")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (cats.map { it.name }.ifEmpty { Inventory.STARTER }).forEach { c ->
                    Chip(c, selected = cat == c, small = true) { cat = c }
                }
            }
            PrimaryButton("Add item", enabled = name.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                onAdd(cat, name, where, qty.toIntOrNull() ?: 1)
                name = ""; where = ""; qty = "1"
            }
        }
    }
}

@Composable
private fun ItemDetail(item: InvItem, onGone: () -> Unit, onClose: () -> Unit) {
    Card {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Inventory.tag(item.no), color = Primary, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                TextAction("Close", Muted) { onClose() }
            }
            Text(item.name, color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Sub("${item.where.ifBlank { "No place yet" }} · ×${item.qty}")
            if (item.notes.isNotBlank()) Sub(item.notes)
            TagLabel(item.no)
            TextAction("Mark as gone", Warn) { onGone() }
            Sub("Gone keeps the number, so a printed tag never points at another item.")
        }
    }
}

/** The QR and number as they'll print (print to the Phomemo is the next step). */
@Composable
private fun TagLabel(no: Int) {
    val grid = remember(no) { InventoryLabel.qr(no) }
    Row(Modifier.fillMaxWidth().background(Surface2).padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Canvas(Modifier.size(84.dp).background(Color.White).padding(6.dp)) {
            val n = grid.size
            if (n == 0) return@Canvas
            val cell = size.width / n
            grid.forEachIndexed { y, row ->
                row.forEachIndexed { x, dark ->
                    if (dark) drawRect(Color.Black, topLeft = androidx.compose.ui.geometry.Offset(x * cell, y * cell), size = androidx.compose.ui.geometry.Size(cell + 0.5f, cell + 0.5f))
                }
            }
        }
        Column {
            Text(Inventory.tag(no), color = TextMain, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Sub(InventoryLabel.payload(no))
        }
    }
}
