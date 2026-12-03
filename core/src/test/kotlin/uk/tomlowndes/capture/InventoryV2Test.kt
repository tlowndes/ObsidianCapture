package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class InventoryV2Test {
    private val today = LocalDate.of(2026, 11, 30)
    private val empty = listOf(InvCategory("Cables", emptyList()))

    @Test fun `price, bought and warranty survive a save and reload`() {
        val (cats, _) = Inventory.add(empty, "Cables", "Mac charger", "Bag", 1, price = 24.99,
            bought = LocalDate.of(2025, 3, 14), warrantyUntil = LocalDate.of(2027, 3, 14))
        val text = Inventory.render(cats.single())
        val back = Inventory.parse("Cables", text).items.single()
        assertEquals(24.99, back.price!!, 0.001)
        assertEquals(LocalDate.of(2025, 3, 14), back.bought)
        assertEquals(LocalDate.of(2027, 3, 14), back.warrantyUntil)
        assertTrue(text.contains("| £24.99 | 2025-03-14 | 2027-03-14 |"))
    }

    @Test fun `old five-column rows still read`() {
        val text = "---\ncategory: Books\n---\n# Books\n\n| No. | Item | Where | Qty | Notes |\n|---|---|---|---|---|\n| 0002 | Dune | Shelf 1 | 2 | signed |\n"
        val item = Inventory.parse("Books", text).items.single()
        assertEquals("signed", item.notes)
        assertEquals(2, item.qty)
        assertNull(item.price)
    }

    @Test fun `totals add up priced items and flag warranties ending soon`() {
        var (cats, _) = Inventory.add(empty, "Cables", "Charger", qty = 2, price = 10.0, warrantyUntil = LocalDate.of(2027, 1, 10))
        cats = Inventory.add(cats, "Cables", "Cable", price = 3.5).first
        cats = Inventory.add(cats, "Cables", "Old lamp", price = 50.0, warrantyUntil = LocalDate.of(2030, 1, 1)).first
        val t = Inventory.totals(cats, today)
        assertEquals(4, t.items)
        assertEquals(20.0 + 3.5 + 50.0, t.worth, 0.001)
        assertEquals(3, t.priced)
        assertEquals(listOf("Charger"), t.warrantiesSoon.map { it.name })
    }

    @Test fun `new category is added once and needs a name`() {
        val cats = Inventory.newCategory(empty, " Tools ")
        assertEquals(listOf("Cables", "Tools"), cats.map { it.name })
        assertEquals(cats, Inventory.newCategory(cats, "tools"))
        assertEquals(cats, Inventory.newCategory(cats, "  "))
    }

    @Test fun `identify reads the JSON even with prose around it`() {
        val g = InventoryIdentify.parse("Sure! {\"name\":\"Lego 2x4 brick, blue\",\"category\":\"lego\",\"confidence\":0.91} Hope that helps.")!!
        assertEquals("Lego 2x4 brick, blue", g.name)
        assertEquals(0.91, g.confidence, 0.001)
        assertEquals("Lego", InventoryIdentify.categoryFor(g, listOf("Cables", "Lego")))
        assertEquals("Tools", InventoryIdentify.categoryFor(InventoryIdentify.Guess("x", "Tools", 0.5), listOf("Cables")))
    }

    @Test fun `unknown or broken identify replies give no guess`() {
        assertNull(InventoryIdentify.parse("{\"name\":\"Unknown item\",\"confidence\":0}"))
        assertNull(InventoryIdentify.parse("I can't tell"))
        assertNull(InventoryIdentify.parse("{broken"))
    }

    @Test
    fun onDeviceLabelsUseTopLabelWhenConfident() {
        val g = InventoryIdentify.fromLabels(
            listOf(InventoryIdentify.Label("cable", 0.4f), InventoryIdentify.Label("electronics", 0.9f)),
            listOf("Tech", "Books"),
        )
        assertEquals("Electronics", g?.name)
        assertEquals(null, g?.category)
    }

    @Test
    fun onDeviceLabelsFallBackToClaudeWhenUnsure() {
        assertNull(InventoryIdentify.fromLabels(listOf(InventoryIdentify.Label("cable", 0.5f)), listOf("Tech")))
        assertNull(InventoryIdentify.fromLabels(emptyList(), listOf("Tech")))
    }
}
