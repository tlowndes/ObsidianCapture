package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

class DrinksTest {
    @get:Rule val tmp = TemporaryFolder()
    private val day = LocalDate.of(2026, 12, 29)
    private val old = """
        # Habits

        ## Habits
        - Walk 20 min
        - ☕ Coffee · counter 2 cups +1 max
        My own note about habits.

        ## Water
        goal: 2000 ml

        ## Log
        | Date | Water ml | Done |
        |---|---|---|
        | 2026-12-28 | 500 | Walk 20 min, Coffee=2 |
    """.trimIndent() + "\n"

    private fun vault(text: String = old): Vault = FileVault(tmp.newFolder()).also {
        it.mkdirs(FlightNotes.DIR)
        VaultIo.write(it, it.create(FlightNotes.DIR, "Habits", "md"), text)
    }

    private fun drink(n: HabitsNote, name: String) = n.drinks.drinks.first { it.name == name }

    @Test fun `an older note has water, coffee and monster`() {
        val n = Habits.parse(old)
        assertEquals(listOf("Water", "Coffee", "Monster"), n.drinks.drinks.map { it.name })
        assertFalse(n.drinks.caffeine)
        assertEquals(2, Drinks.count(n, drink(n, "Coffee"), day.minusDays(1)))
        assertEquals(2, Drinks.count(n, drink(n, "Water"), day.minusDays(1)))
    }

    @Test fun `adding and undoing keeps everything else in the note`() {
        val v = vault()
        val n = Habits.load(v)
        Drinks.add(v, day, drink(n, "Coffee"))
        Drinks.add(v, day, drink(n, "Water"))
        Drinks.add(v, day, drink(n, "Monster"))
        Drinks.add(v, day, drink(n, "Monster"), -1)
        Drinks.add(v, day, drink(n, "Monster"), -1)
        val text = VaultIo.read(v, Habits.PATH)
        assertTrue(text.contains("My own note about habits."))
        assertTrue(text.contains("| 2026-12-28 | 500 | Walk 20 min, Coffee=2 |"))
        assertTrue(text.contains("| 2026-12-29 | 250 | Coffee=1 |"))
        assertFalse(text.contains("## Drinks"))
    }

    @Test fun `the drinks list round-trips and renaming moves the counts`() {
        val v = vault()
        val list = Habits.load(v).drinks
        val next = list.copy(
            drinks = list.drinks.map { if (it.name == "Coffee") it.copy(name = "Flat white", mg = 130) else it } + Drink("Tea", "🫖", 40),
            caffeine = true,
        )
        Drinks.save(v, next, mapOf("Coffee" to "Flat white"))
        val n = Habits.load(v)
        assertEquals(next, n.drinks)
        assertEquals(2, Drinks.count(n, drink(n, "Flat white"), day.minusDays(1)))
        assertEquals(260, Drinks.caffeineMg(n, day.minusDays(1)))
        assertTrue(n.all.any { it.name == "Flat white" && it.counter })
        assertTrue(VaultIo.read(v, Habits.PATH).contains("My own note about habits."))
        assertEquals(next, Habits.parse(Habits.text(n)).drinks)
    }

    @Test fun `renamed water still counts as water`() {
        val v = vault()
        val list = Habits.load(v).drinks
        Drinks.save(v, list.copy(drinks = list.drinks.map { if (it.water) it.copy(name = "Squash") else it }), mapOf("Water" to "Squash"))
        val n = Habits.load(v)
        Drinks.add(v, day, drink(n, "Squash"))
        assertEquals(250, Habits.load(v).day(day).waterMl)
        assertEquals("Water", Habits.load(v).water!!.name)
    }
}
