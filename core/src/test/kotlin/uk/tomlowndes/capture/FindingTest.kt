package uk.tomlowndes.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalDateTime

class FindingTest {
    @get:Rule val tmp = TemporaryFolder()
    private val today = LocalDate.of(2026, 11, 20)
    private val now = LocalDateTime.of(2026, 11, 20, 12, 15)

    @Test fun `last seen round-trips, orders and searches`() {
        val car = Seen(now.minusHours(2), "🚗", "Car", "Bay 41", "NCP Broad St, Level 2", 52.48, -1.9, "20261120-101500.jpg")
        val keys = Seen(now.minusDays(5), "🔑", "Spare keys", place = "Kitchen drawer", found = today.minusDays(2))
        val old = Seen(now.minusDays(60), "🔌", "Charger", found = today.minusDays(40))
        assertEquals(car, LastSeen.line(LastSeen.format(car)))
        assertEquals(keys, LastSeen.line(LastSeen.format(keys)))
        assertEquals(listOf(car, keys), LastSeen.ordered(listOf(keys, old, car), today))
        assertEquals(listOf(car), LastSeen.search(listOf(car, keys), "where's my car"))
        assertEquals(listOf(keys), LastSeen.search(listOf(car, keys), "kitchen"))
        assertEquals("2h ago", LastSeen.ago(car.at, now))
    }

    @Test fun `last seen saves newest first and clears old found ones`() {
        val v = FileVault(tmp.root)
        val old = Seen(now.minusDays(60), "🔌", "Charger", found = today.minusDays(40))
        LastSeen.add(v, old, today.minusDays(40))
        val car = Seen(now, "🚗", "Car")
        LastSeen.add(v, car, today)
        assertEquals(listOf(car), LastSeen.load(v))
        LastSeen.markFound(v, car, today)
        assertEquals(today, LastSeen.load(v).single().found)
    }

    @Test fun `returns count down, step on and buzz before the day`() {
        val boots = Return("Boots", "ASOS", today.plusDays(1), ReturnStep.PACKED)
        val lamp = Return("Desk lamp", "IKEA", Returns.byFor(today.minusDays(21), 30))
        val jacket = Return("Jacket", "Uniqlo", today.minusDays(3), ReturnStep.REFUNDED)
        listOf(boots, lamp, jacket).forEach { assertEquals(it, Returns.line(Returns.format(it))) }
        assertEquals(LocalDate.of(2026, 11, 29), lamp.by)
        assertEquals("1 day", Returns.countdown(boots, today))
        assertEquals("9 days", Returns.countdown(lamp, today))
        assertEquals("2 days late", Returns.countdown(boots, today.plusDays(3)))
        assertEquals(listOf(boots, lamp, jacket), Returns.ordered(listOf(jacket, lamp, boots), today))
        val b = Returns.buzzes(listOf(boots, lamp, jacket), now)
        // Boots' 3-days-before buzz has gone; the rest are at 09:00.
        assertEquals(listOf(today.plusDays(1).atTime(9, 0), today.plusDays(6).atTime(9, 0), today.plusDays(9).atTime(9, 0)), b.map { it.first })
        assertNull(Returns.line("- [ ] No date · Shop"))
    }

    @Test fun `order emails fill in a return`() {
        val mail = "Hi Tom,\nYour order has been delivered.\n\nChelsea Boots in Black\nSize: 9\nQty: 1\n\nFree 28-day returns.\nOrder number 123"
        assertTrue(ReturnMail.looksLikeOrder(mail))
        assertEquals(ReturnGuess("Chelsea Boots in Black", "ASOS", 28), ReturnMail.guess(mail, "Your ASOS order is here"))
        assertEquals(30, ReturnMail.guess("You can return items within 30 days of your order from Studio Shop").windowDays)
        assertEquals("Studio Shop", ReturnMail.guess("Thanks for your order from Studio Shop").shop)
        assertTrue(!ReturnMail.looksLikeOrder("See you at the gym later"))
        // "Next" only counts as a shop on its own, not inside another word.
        assertEquals("", ReturnMail.guess("Your order: nextdoor lamp").shop)
    }

    @Test fun `returns are kept in the note`() {
        val v = FileVault(tmp.root)
        val r = Return("Boots", "ASOS", today.plusDays(1))
        Returns.add(v, r)
        Returns.update(v, r, r.copy(step = ReturnStep.DROPPED, receipt = "r.jpg"))
        assertEquals(ReturnStep.DROPPED, Returns.load(v).single().step)
        assertTrue(v.read(Returns.NOTE)!!.startsWith("# Returns"))
    }
}
