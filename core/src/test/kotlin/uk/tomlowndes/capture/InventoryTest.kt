package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InventoryTest {
    private val empty = listOf(InvCategory("Cables", emptyList()))

    @Test fun `numbers are global and never reused`() {
        var (cats, a) = Inventory.add(empty, "Cables", "USB-C 1m")
        val (c2, b) = Inventory.add(cats, "Books", "Design of Everyday Things", where = "Shelf 2")
        assertEquals(1, a.no)
        assertEquals(2, b.no)
        cats = Inventory.markGone(c2, 1)
        val (_, c) = Inventory.add(cats, "Lego", "2x4 brick")
        assertEquals(3, c.no)
    }

    @Test fun `tags are four digits`() {
        assertEquals("0014", Inventory.tag(14))
        assertEquals("0143", Inventory.tag(143))
    }

    @Test fun `search finds by tag number, name, place and notes`() {
        val (cats, _) = Inventory.add(empty, "Cables", "USB-C 1m", where = "Desk drawer", notes = "spare for monitor")
        assertEquals("USB-C 1m", Inventory.search(cats, "0001").single().name)
        assertEquals("USB-C 1m", Inventory.search(cats, "1").single().name)
        assertEquals("USB-C 1m", Inventory.search(cats, "usb").single().name)
        assertEquals("USB-C 1m", Inventory.search(cats, "DESK").single().name)
        assertEquals("USB-C 1m", Inventory.search(cats, "monitor").single().name)
        assertTrue(Inventory.search(cats, "").isEmpty())
    }

    @Test fun `gone items drop out of search but keep their number`() {
        val (cats, _) = Inventory.add(empty, "Cables", "Old cable")
        val gone = Inventory.markGone(cats, 1)
        assertTrue(Inventory.search(gone, "old").isEmpty())
        assertEquals(1, Inventory.search(gone, "old", withGone = true).size)
        assertEquals(2, Inventory.nextNo(gone))
    }

    @Test fun `move keeps the number and creates the target category`() {
        val (cats, _) = Inventory.add(empty, "Cables", "Charger")
        val moved = Inventory.move(cats, 1, "Other")
        assertTrue(moved.first { it.name == "Cables" }.items.isEmpty())
        assertEquals(1, moved.first { it.name == "Other" }.items.single().no)
    }

    @Test fun `render and parse round trip`() {
        var (cats, _) = Inventory.add(empty, "Cables", "USB-C 1m", where = "Desk drawer", qty = 3)
        cats = Inventory.markGone(cats, 1).map { it.copy(updated = "2026-11-30") }
        val text = Inventory.render(cats.single())
        val back = Inventory.parse("Cables", text)
        assertEquals(cats.single().items, back.items)
        assertEquals("2026-11-30", back.updated)
        assertTrue(text.contains("| 0001 | USB-C 1m (gone) | Desk drawer | 3 |"))
    }

    @Test fun `parse ignores prose and hand edits outside the table`() {
        val text = "---\ncategory: Books\n---\n# Books\n\nMy notes here.\n\n| No. | Item | Where | Qty | Notes |\n|---|---|---|---|---|\n| 0002 | Dune | Shelf 1 | 1 | |\n"
        val c = Inventory.parse("Books", text)
        assertEquals(listOf(InvItem(2, "Dune", "Shelf 1", 1, "")), c.items)
    }
}
