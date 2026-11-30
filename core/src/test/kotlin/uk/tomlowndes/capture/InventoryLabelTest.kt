package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InventoryLabelTest {
    @Test fun `payload carries the padded tag number`() {
        assertEquals("CAP-INV:0014", InventoryLabel.payload(14))
    }

    @Test fun `scanned and typed tags all read back to the number`() {
        assertEquals(14, InventoryLabel.parse("CAP-INV:0014"))
        assertEquals(14, InventoryLabel.parse("0014"))
        assertEquals(14, InventoryLabel.parse(" #14 "))
        assertEquals(143, InventoryLabel.parse("143"))
    }

    @Test fun `text that isn't a tag is rejected`() {
        assertNull(InventoryLabel.parse("https://example.com"))
        assertNull(InventoryLabel.parse("0"))
        assertNull(InventoryLabel.parse(""))
        assertNull(InventoryLabel.parse("CAP-INV:abc"))
    }

    @Test fun `qr is a square grid of cells`() {
        val q = InventoryLabel.qr(14)
        assertTrue(q.isNotEmpty())
        assertTrue(q.all { it.size == q.size })
        assertTrue(q.any { row -> row.any { it } })
    }

    @Test fun `label lines show the tag, name and place`() {
        val item = InvItem(14, "The Design of Everyday Things", where = "Shelf 2")
        assertEquals(listOf("0014", "The Design of Everyday Things", "Shelf 2"), InventoryLabel.lines(item))
        assertEquals(listOf("0014", "Cable"), InventoryLabel.lines(InvItem(14, "Cable")))
    }
}
